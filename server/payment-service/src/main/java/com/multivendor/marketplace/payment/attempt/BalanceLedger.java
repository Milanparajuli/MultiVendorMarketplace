package com.multivendor.marketplace.payment.attempt;

import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.payment.PaymentErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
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

    public Balance current(UUID orderId) {
        return jdbc.sql("select order_id, verified_paid, refunded, sequence from order_balances where order_id = :o").param("o", orderId)
                .query(Balance.class).optional().orElse(new Balance(orderId, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2), 0));
    }

    public Balance credit(UUID orderId, BigDecimal amount) {
        Balance b = jdbc.sql("""
                insert into order_balances (order_id, verified_paid, refunded, sequence, updated_at) values (:o, :a, 0, 1, :t)
                on conflict (order_id) do update set verified_paid = order_balances.verified_paid + :a,
                    sequence = order_balances.sequence + 1, updated_at = :t
                returning order_id, verified_paid, refunded, sequence""")
                .param("o", orderId).param("a", amount).param("t", Timestamp.from(clock.instant())).query(Balance.class).single();
        publish(b);
        return b;
    }

    /** @throws BusinessException REFUND_EXCEEDS_PAID if the order has not received that much net */
    public Balance refund(UUID orderId, BigDecimal amount) {
        Balance b = jdbc.sql("""
                update order_balances set refunded = refunded + :a, sequence = sequence + 1, updated_at = :t
                where order_id = :o and refunded + :a <= verified_paid
                returning order_id, verified_paid, refunded, sequence""")
                .param("o", orderId).param("a", amount).param("t", Timestamp.from(clock.instant())).query(Balance.class).optional()
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.REFUND_EXCEEDS_PAID));
        publish(b);
        return b;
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
