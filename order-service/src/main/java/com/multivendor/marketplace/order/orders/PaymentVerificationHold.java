package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.orders.OrderViews.PaymentTerms;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps a prepaid order (and its stock) waiting while staff verify a bank transfer or QR payment the customer
 * reported, so a payment made just before the deadline does not lose the order. The deadline becomes "now +
 * ORDER_VERIFICATION_WINDOW" (never earlier than it was), once per order: reporting again does not extend it, so
 * fake reports cannot hold stock for ever.
 */
@Service
public class PaymentVerificationHold {

    private final OrderService orders;
    private final InventoryClient inventory;
    private final TenantEntitlements entitlements;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PaymentVerificationHold(OrderService orders, InventoryClient inventory, TenantEntitlements entitlements, JdbcClient jdbc,
                                   AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.inventory = inventory;
        this.entitlements = entitlements;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private record State(String number, String status, String method, String paymentStatus, Instant due, Instant requested) {
    }

    public PaymentTerms hold(UUID orderId) {
        State s = state(orderId);
        // To the database's precision, so the order and the stock hold get exactly the same time.
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        check(s, now);
        if (s.requested() != null) {
            return orders.paymentTerms(orderId);
        }
        Entitlements rules = entitlements.current();
        Instant window = now.plus(rules.duration(Setting.ORDER_VERIFICATION_WINDOW));
        Instant due = window.isAfter(s.due()) ? window : s.due();
        // Stock first: if the hold has already ended the items may be sold, and the order cannot wait.
        try {
            InternalResponses.data(inventory.extend(s.number(), new InventoryClient.ExtendRequest(due.plus(rules.duration(Setting.ORDER_RESERVATION_GRACE)))));
        } catch (BusinessException ex) {
            if ("RESERVATION_EXPIRED".equals(ex.getErrorCode().code())) {
                throw new BusinessException(OrderErrorCode.PAYMENT_DEADLINE_PASSED);
            }
            throw ex;
        }
        tx.executeWithoutResult(st -> {
            // Guarded: the deadline job may have cancelled the order meanwhile, or another report got here first.
            int changed = jdbc.sql("""
                            update customer_orders set payment_due_at = :due, payment_verification_requested_at = :now, version = version + 1
                            where id = :id and status <> 'CANCELLED' and payment_due_at >= :now and payment_verification_requested_at is null
                              and payment_status in ('UNPAID', 'PARTIALLY_PAID')""")
                    .param("due", Timestamp.from(due)).param("now", Timestamp.from(now)).param("id", orderId).update();
            if (changed == 0) {
                check(state(orderId), now);
                return;
            }
            audit.record("PAYMENT_VERIFICATION_HOLD", "ORDER", orderId, Map.of("paymentDueAt", due.toString()));
        });
        return orders.paymentTerms(orderId);
    }

    private void check(State s, Instant now) {
        if (s.due() == null || "CANCELLED".equals(s.status()) || !PaymentMethod.valueOf(s.method()).prepaid()
                || !(s.paymentStatus().equals("UNPAID") || s.paymentStatus().equals("PARTIALLY_PAID"))) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_PAYABLE);
        }
        if (s.requested() == null && s.due().isBefore(now)) {
            throw new BusinessException(OrderErrorCode.PAYMENT_DEADLINE_PASSED);
        }
    }

    private State state(UUID orderId) {
        return jdbc.sql("""
                        select order_number, status, payment_method, payment_status, payment_due_at, payment_verification_requested_at
                        from customer_orders where id = :id""")
                .param("id", orderId)
                .query((rs, i) -> new State(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), ts(rs.getTimestamp(5)),
                        ts(rs.getTimestamp(6))))
                .optional().orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
