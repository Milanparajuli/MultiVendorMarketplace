package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.coupon.CouponService;
import com.multivendor.marketplace.order.event.OrderEvents;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Every status change of an order goes through here, inside the caller's transaction: the transition is checked,
 * history and audit are written, the order's totals and statuses are recomputed, and the stock events are
 * published. Callers only decide who may do what.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class OrderWorkflow {

    /** Who ended a vendor order. */
    public enum Party { CUSTOMER, VENDOR, STAFF, SYSTEM }

    private final OrderEvents events;
    private final CouponService coupons;
    private final AuditTrail audit;
    private final JdbcClient jdbc;
    private final Clock clock;

    public OrderWorkflow(OrderEvents events, CouponService coupons, AuditTrail audit, JdbcClient jdbc, Clock clock) {
        this.events = events;
        this.coupons = coupons;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void placed(CustomerOrder order, String actor) {
        history(order, null, null, order.getStatus().name(), actor, null);
        for (VendorOrder part : order.getVendorOrders()) {
            history(order, part, null, part.getStatus().name(), actor, null);
        }
        audit.record("ORDER_PLACED", "CUSTOMER_ORDER", order.getId(), Map.of("orderNumber", order.getOrderNumber(),
                "totalPayable", order.getTotalPayable().toPlainString()));
        events.placed(order);
    }

    public void accept(VendorOrder part, String actor) {
        Instant now = clock.instant();
        if (part.getStatus() == VendorOrderStatus.AWAITING_ACCEPTANCE && !part.getCustomerOrder().readyToShip()) {
            throw new BusinessException(OrderErrorCode.PAYMENT_REQUIRED_BEFORE_ACCEPTANCE);
        }
        VendorOrderStatus previous = part.accept(now);
        changed(part, previous, actor, null, "VENDOR_ORDER_ACCEPTED");
        events.vendorOrderStatusChanged(part, null, null);
    }

    /**
     * Ends parts that have not been dispatched (rejection, cancellation, no response, payment not received, or
     * goods back after failed delivery). Their stock is released when it is still held; the order's total drops
     * by their net value (guide 7.2); a fully cancelled order frees its coupon.
     */
    public void end(CustomerOrder order, List<VendorOrder> parts, VendorOrderStatus target, Party by, String reason, String actor) {
        Instant now = clock.instant();
        Set<UUID> heldVariants = new HashSet<>();
        for (VendorOrder part : parts) {
            boolean stockStillHeld = part.getStatus().beforeDispatch();
            VendorOrderStatus previous = part.end(target, by.name(), reason, now);
            if (stockStillHeld) {
                heldVariants.addAll(part.variantIds());
            }
            history(order, part, previous.name(), target.name(), actor, reason);
            audit.record("VENDOR_ORDER_" + target.name(), "VENDOR_ORDER", part.getId(),
                    Map.of("by", by.name(), "reason", reason, "orderNumber", part.getOrderNumber()));
            events.vendorOrderStatusChanged(part, by.name(), reason);
        }
        CustomerOrderStatus before = order.getStatus();
        order.recompute(now);
        if (order.getStatus() == CustomerOrderStatus.CANCELLED) {
            order.cancelReason(reason);
            if (order.getCouponId() != null) {
                coupons.release(order.getCouponId(), order.getId());
            }
        }
        orderStatusChanged(order, before, actor, reason);
        events.refundDue(order, reason);
        if (!heldVariants.isEmpty()) {
            events.stockReleased(order, heldVariants, reason);
        }
    }

    public void dispatch(VendorOrder part, String actor) {
        CustomerOrder order = part.getCustomerOrder();
        if (!order.readyToShip()) {
            throw new BusinessException(OrderErrorCode.PAYMENT_REQUIRED_BEFORE_DISPATCH);
        }
        boolean firstDispatch = part.getStatus() == VendorOrderStatus.ACCEPTED;
        VendorOrderStatus previous = part.dispatch(clock.instant());
        changed(part, previous, actor, null, firstDispatch ? "VENDOR_ORDER_DISPATCHED" : "VENDOR_ORDER_REDISPATCHED");
        if (firstDispatch) {
            events.dispatched(part);
        }
        events.vendorOrderStatusChanged(part, null, null);
    }

    public void delivered(VendorOrder part, DeliveryRecord record, String actor) {
        VendorOrderStatus previous = part.delivered(clock.instant());
        deliveryEvent(part, "DELIVERED", record, actor);
        changed(part, previous, actor, null, "VENDOR_ORDER_DELIVERED");
        events.delivered(part);
        events.vendorOrderStatusChanged(part, null, null);
    }

    public void deliveryFailed(VendorOrder part, DeliveryRecord record, String actor) {
        VendorOrderStatus previous = part.deliveryFailed();
        deliveryEvent(part, "FAILED", record, actor);
        changed(part, previous, actor, record.failureReason(), "VENDOR_ORDER_DELIVERY_FAILED");
        events.vendorOrderStatusChanged(part, null, record.failureReason());
    }

    /** @return true if the order became fully paid with this update */
    public boolean paymentsChanged(CustomerOrder order, BigDecimal verified, BigDecimal refunded, long sequence) {
        CustomerOrderStatus status = order.getStatus();
        PaymentStatus before = order.getPaymentStatus();
        boolean nowPaid = order.applyPayments(verified, refunded, sequence, clock.instant());
        if (order.getPaymentStatus() != before) {
            audit.record("ORDER_PAYMENT_STATUS_CHANGED", "CUSTOMER_ORDER", order.getId(),
                    Map.of("from", before.name(), "to", order.getPaymentStatus().name(), "verifiedPaid", verified.toPlainString(),
                            "refunded", refunded.toPlainString()));
        }
        orderStatusChanged(order, status, "payment-service", null);
        if (nowPaid) {
            events.paymentCompleted(order);
            if (order.getPaymentMethod().prepaid()) {
                List<VendorOrder> waiting = order.getVendorOrders().stream()
                        .filter(v -> v.getStatus() == VendorOrderStatus.AWAITING_ACCEPTANCE).toList();
                waiting.forEach(v -> v.restartAcceptance(order.getPlacedAt(), clock.instant()));
                events.readyForStores(order, waiting);
            }
        }
        events.refundDue(order, "Paid more than the order owes.");
        return nowPaid;
    }

    private void changed(VendorOrder part, VendorOrderStatus previous, String actor, String reason, String action) {
        CustomerOrder order = part.getCustomerOrder();
        history(order, part, previous.name(), part.getStatus().name(), actor, reason);
        Map<String, Object> details = new HashMap<>();
        details.put("orderNumber", part.getOrderNumber());
        details.put("from", previous.name());
        audit.record(action, "VENDOR_ORDER", part.getId(), details);
        CustomerOrderStatus before = order.getStatus();
        order.recompute(clock.instant());
        orderStatusChanged(order, before, actor, reason);
    }

    private void orderStatusChanged(CustomerOrder order, CustomerOrderStatus before, String actor, String reason) {
        if (order.getStatus() != before) {
            history(order, null, before.name(), order.getStatus().name(), actor, reason);
        }
    }

    private void history(CustomerOrder order, VendorOrder part, String from, String to, String actor, String reason) {
        jdbc.sql("""
                        insert into order_status_history (id, customer_order_id, vendor_order_id, from_status, to_status, actor, reason, occurred_at)
                        values (:id, :order, :part, :from, :to, :actor, :reason, :at)
                        """)
                .param("id", UuidV7.generate()).param("order", order.getId()).param("part", part == null ? null : part.getId())
                .param("from", from).param("to", to).param("actor", actor).param("reason", reason)
                .param("at", Timestamp.from(clock.instant()))
                .update();
    }

    private void deliveryEvent(VendorOrder part, String outcome, DeliveryRecord r, String actor) {
        jdbc.sql("""
                        insert into delivery_events (id, vendor_order_id, attempt, outcome, proof_type, proof_reference, failure_reason,
                                                     cost_borne_by, notes, recorded_by, occurred_at)
                        values (:id, :part, :attempt, :outcome, :proofType, :proofRef, :failure, :cost, :notes, :actor, :at)
                        """)
                .param("id", UuidV7.generate()).param("part", part.getId()).param("attempt", part.getDeliveryAttempts())
                .param("outcome", outcome).param("proofType", r.proofType()).param("proofRef", r.proofReference())
                .param("failure", r.failureReason()).param("cost", r.costBorneBy()).param("notes", r.notes())
                .param("actor", actor).param("at", Timestamp.from(clock.instant()))
                .update();
    }

    /** Proof for a delivery, or the reason and cost bearer for a failed attempt (guide 8.4, 8.5). */
    public record DeliveryRecord(String proofType, String proofReference, String failureReason, String costBorneBy, String notes) {
    }
}
