package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What each order has received and refunded, the single source of truth for order-service. Every change is one
 * atomic row update that bumps the sequence, and is published (outbox, same transaction) as absolute totals.
 * Call inside a transaction.
 */
@Component
public class BalanceLedger {

    public static final String EVENT = "payment.balance-changed";
    /** One receipt, for accounting: which channel the money came in through. */
    public static final String RECEIVED = "payment.received";
    /** One refund paid out, for accounting. */
    public static final String REFUNDED = "payment.refunded";

    private final JdbcClient jdbc;
    private final OutboxPublisher outbox;
    private final Clock clock;

    public BalanceLedger(JdbcClient jdbc, OutboxPublisher outbox, Clock clock) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.clock = clock;
    }

    public record Balance(UUID orderId, BigDecimal verifiedPaid, BigDecimal refunded, long sequence) {
        public BigDecimal net() {
            return verifiedPaid.subtract(refunded);
        }
    }

    /**
     * One movement of money, as accounting books it.
     *
     * @param sourceId  the payment attempt, manual payment or refund: unique, so accounting books it once
     * @param channel   ESEWA, KHALTI, BANK_TRANSFER, QR or CASH_ON_DELIVERY
     * @param reference the provider transaction, bank reference or refund reference, if any
     */
    /** customerId: who paid (and is refunded), for their notification. */
    public record Movement(UUID sourceId, String orderNumber, String channel, String reference, Instant at, UUID customerId) {
    }

    public Balance current(UUID orderId) {
        return jdbc.sql("select order_id, verified_paid, refunded, sequence from order_balances where order_id = :o").param("o", orderId)
                .query(Balance.class).optional().orElse(new Balance(orderId, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), 0));
    }

    public Balance credit(UUID orderId, BigDecimal amount, Movement movement) {
        Balance b = jdbc.sql("""
                insert into order_balances (order_id, verified_paid, refunded, sequence, updated_at) values (:o, :a, 0, 1, :t)
                on conflict (order_id) do update set verified_paid = order_balances.verified_paid + :a,
                    sequence = order_balances.sequence + 1, updated_at = :t
                returning order_id, verified_paid, refunded, sequence""")
                .param("o", orderId).param("a", amount).param("t", Timestamp.from(clock.instant())).query(Balance.class).single();
        publish(b);
        publishMovement(RECEIVED, orderId, amount, movement);
        return b;
    }

    /** @throws BusinessException REFUND_EXCEEDS_PAID if the order has not received that much net */
    public Balance refund(UUID orderId, BigDecimal amount, Movement movement) {
        Balance b = jdbc.sql("""
                update order_balances set refunded = refunded + :a, sequence = sequence + 1, updated_at = :t
                where order_id = :o and refunded + :a <= verified_paid
                returning order_id, verified_paid, refunded, sequence""")
                .param("o", orderId).param("a", amount).param("t", Timestamp.from(clock.instant())).query(Balance.class).optional()
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID));
        publish(b);
        publishMovement(REFUNDED, orderId, amount, movement);
        return b;
    }

    private void publishMovement(String type, UUID orderId, BigDecimal amount, Movement m) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", m.sourceId());
        payload.put("orderId", orderId);
        payload.put("orderNumber", m.orderNumber());
        payload.put("customerId", m.customerId());
        payload.put("channel", m.channel());
        payload.put("amount", amount);
        payload.put("reference", m.reference());
        payload.put("occurredAt", m.at());
        outbox.publish(type, m.sourceId(), payload);
    }

    private void publish(Balance b) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderId", b.orderId());
        payload.put("verifiedPaid", b.verifiedPaid());
        payload.put("refunded", b.refunded());
        payload.put("sequence", b.sequence());
        outbox.publish(EVENT, b.orderId(), payload);
    }
}
