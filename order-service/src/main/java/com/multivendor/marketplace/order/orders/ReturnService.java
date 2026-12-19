package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.event.OrderEvents;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Customer returns: the customer asks while the item's return window is open; the store approves or rejects, then
 * records the units as received (resaleable ones go back on sale). A received return takes its amount off what the
 * order owes, so the order shows the refund due; finance pays it with payment-service's refund flow.
 */
@Service
public class ReturnService {

    private final CustomerOrderRepository orders;
    private final InventoryClient inventory;
    private final VendorAccess access;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;
    private final OrderEvents events;
    private final TransactionTemplate tx;

    public ReturnService(CustomerOrderRepository orders, InventoryClient inventory, VendorAccess access, JdbcClient jdbc,
                         AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager, OrderEvents events) {
        this.events = events;
        this.orders = orders;
        this.inventory = inventory;
        this.access = access;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public UUID request(UUID vendorOrderId, UUID variantId, int quantity, ReturnReason reason, String details) {
        UUID customer = CurrentUser.require().id();
        return tx.execute(status -> {
            UUID orderId = orders.findIdByVendorOrderId(vendorOrderId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
            CustomerOrder order = orders.findByIdAndCustomerId(orderId, customer)
                    .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
            VendorOrder part = order.vendorOrder(vendorOrderId).orElseThrow();
            OrderItem item = part.getItems().stream().filter(i -> i.getVariantId().equals(variantId)).findFirst()
                    .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
            Instant now = clock.instant();
            if (part.getStatus() != VendorOrderStatus.DELIVERED || item.getReturnWindowEndsAt() == null
                    || !now.isBefore(item.getReturnWindowEndsAt())) {
                throw new BusinessException(OrderErrorCode.RETURN_NOT_ALLOWED);
            }
            // One request at a time per part, so two requests cannot both claim the same units.
            jdbc.sql("select id from vendor_orders where id = :id for update").param("id", vendorOrderId).query(UUID.class).single();
            var taken = jdbc.sql("""
                            select coalesce(sum(quantity), 0) as units, coalesce(sum(refund_amount), 0) as amount from return_requests
                            where vendor_order_id = :part and variant_id = :variant and status not in ('CANCELLED', 'REJECTED')
                            """)
                    .param("part", vendorOrderId).param("variant", variantId)
                    .query((rs, n) -> new Object[]{rs.getInt("units"), rs.getBigDecimal("amount")}).single();
            int units = (int) taken[0];
            if (units + quantity > item.getQuantity()) {
                throw new BusinessException(OrderErrorCode.RETURN_QUANTITY_EXCEEDED);
            }
            // The paid amount for these units; the last units take what is left, so rounding never over-refunds.
            BigDecimal amount = units + quantity == item.getQuantity()
                    ? item.getNetAmount().subtract((BigDecimal) taken[1])
                    : item.getNetAmount().multiply(BigDecimal.valueOf(quantity)).divide(BigDecimal.valueOf(item.getQuantity()), 2, RoundingMode.DOWN);
            UUID id = UuidV7.generate();
            jdbc.sql("""
                            insert into return_requests (id, customer_order_id, vendor_order_id, vendor_id, customer_id, variant_id, quantity,
                                                         refund_amount, reason, details, status, requested_at, updated_at)
                            values (:id, :order, :part, :vendor, :customer, :variant, :quantity, :amount, :reason, :details, 'REQUESTED', :now, :now)
                            """)
                    .param("id", id).param("order", orderId).param("part", vendorOrderId).param("vendor", part.getVendorId())
                    .param("customer", customer).param("variant", variantId).param("quantity", quantity).param("amount", amount)
                    .param("reason", reason.name()).param("details", details).param("now", Timestamp.from(now))
                    .update();
            audit.record("RETURN_REQUESTED", "RETURN", id, Map.of("vendorOrderId", vendorOrderId, "variantId", variantId,
                    "quantity", quantity, "reason", reason.name()));
            return id;
        });
    }

    /** The customer withdraws a request the store has not decided yet. */
    public void cancel(UUID returnId) {
        UUID customer = CurrentUser.require().id();
        tx.executeWithoutResult(status -> {
            Row r = lock(returnId);
            if (!r.customerId().equals(customer)) {
                throw new BusinessException(OrderErrorCode.RETURN_NOT_FOUND);
            }
            move(r, "REQUESTED", "CANCELLED", Map.of());
            audit.record("RETURN_CANCELLED", "RETURN", returnId, Map.of());
        });
    }

    public void decide(UUID vendorId, UUID returnId, boolean approve, String note) {
        access.require(vendorId, OrderService.RETURNS);
        String actor = CurrentUser.actorOrSystem();
        tx.executeWithoutResult(status -> {
            Row r = forVendor(vendorId, returnId);
            move(r, "REQUESTED", approve ? "APPROVED" : "REJECTED", Map.of("decision_note", note == null ? "" : note,
                    "decided_by", actor, "decided_at", Timestamp.from(clock.instant())));
            audit.record(approve ? "RETURN_APPROVED" : "RETURN_REJECTED", "RETURN", returnId, Map.of("note", note == null ? "" : note));
            var names = jdbc.sql("""
                            select o.order_number, v.vendor_name from customer_orders o join vendor_orders v on v.customer_order_id = o.id
                            where v.id = :part""").param("part", r.vendorOrderId())
                    .query((rs, n) -> new String[]{rs.getString("order_number"), rs.getString("vendor_name")}).single();
            events.returnDecided(new OrderEvents.ReturnDecided(returnId, r.customerOrderId(), names[0], r.customerId(), vendorId,
                    names[1], approve ? "APPROVED" : "REJECTED", note));
        });
    }

    /** The units arrived back: stock is updated and the order owes the return's amount less. */
    public void receive(UUID vendorId, UUID returnId, boolean resaleable) {
        access.require(vendorId, OrderService.RETURNS);
        String actor = CurrentUser.actorOrSystem();
        tx.executeWithoutResult(status -> {
            Row r = forVendor(vendorId, returnId);
            Instant now = clock.instant();
            move(r, "APPROVED", "RECEIVED", Map.of("resaleable", resaleable, "received_by", actor, "received_at", Timestamp.from(now)));
            CustomerOrder order = orders.findById(r.customerOrderId()).orElseThrow();
            VendorOrder part = order.vendorOrder(r.vendorOrderId()).orElseThrow();
            part.addReturned(r.refundAmount());
            order.recompute(now);
            events.refundDue(order, "Returned items were received.");
            OrderItem item = part.getItems().stream().filter(i -> i.getVariantId().equals(r.variantId())).findFirst().orElseThrow();
            // Units of this line already back: the commission reversed so far is the commission on them.
            int before = jdbc.sql("""
                            select coalesce(sum(quantity), 0) from return_requests
                            where vendor_order_id = :part and variant_id = :variant and status = 'RECEIVED' and id <> :id""")
                    .param("part", r.vendorOrderId()).param("variant", r.variantId()).param("id", returnId).query(Integer.class).single();
            BigDecimal commission = item.commissionForUnits(before + r.quantity()).subtract(item.commissionForUnits(before));
            events.returnReceived(new OrderEvents.ReturnReceived(returnId, order.getId(), order.getOrderNumber(), part.getId(),
                    part.getOrderNumber(), part.getVendorId(), item.getId(), item.getVariantId(), item.getSku(), r.quantity(),
                    item.getUnitPrice().multiply(BigDecimal.valueOf(r.quantity())), r.refundAmount(), commission, item.getCommissionRateBps(),
                    r.reason(), resaleable, now));
            try {
                inventory.recordReturn(new InventoryClient.ReturnRequest("RET-" + returnId, r.variantId(), r.quantity(), resaleable));
            } catch (BusinessException ex) {
                // Recorded already by an earlier attempt whose commit here failed: the stock is right.
                if (!"RETURN_ALREADY_RECORDED".equals(ex.getErrorCode().code())) {
                    throw ex;
                }
            }
            audit.record("RETURN_RECEIVED", "RETURN", returnId, Map.of("resaleable", resaleable, "refundAmount", r.refundAmount().toPlainString()));
        });
    }

    private Row forVendor(UUID vendorId, UUID returnId) {
        Row r = lock(returnId);
        if (!r.vendorId().equals(vendorId)) {
            throw new BusinessException(OrderErrorCode.RETURN_NOT_FOUND);
        }
        return r;
    }

    private Row lock(UUID returnId) {
        return jdbc.sql("""
                        select id, customer_order_id, vendor_order_id, vendor_id, customer_id, variant_id, quantity, refund_amount, status,
                               reason
                        from return_requests where id = :id for update
                        """)
                .param("id", returnId).query(Row.class).optional()
                .orElseThrow(() -> new BusinessException(OrderErrorCode.RETURN_NOT_FOUND));
    }

    private void move(Row r, String from, String to, Map<String, Object> columns) {
        if (!r.status().equals(from)) {
            throw new BusinessException(OrderErrorCode.INVALID_RETURN_TRANSITION);
        }
        StringBuilder sql = new StringBuilder("update return_requests set status = :to, updated_at = :now");
        columns.keySet().forEach(c -> sql.append(", ").append(c).append(" = :").append(c));
        var spec = jdbc.sql(sql.append(" where id = :id").toString())
                .param("to", to).param("now", Timestamp.from(clock.instant())).param("id", r.id());
        for (var e : columns.entrySet()) {
            Object value = "decision_note".equals(e.getKey()) && "".equals(e.getValue()) ? null : e.getValue();
            spec = spec.param(e.getKey(), value);
        }
        spec.update();
    }

    record Row(UUID id, UUID customerOrderId, UUID vendorOrderId, UUID vendorId, UUID customerId, UUID variantId, int quantity,
               BigDecimal refundAmount, String status, String reason) {
    }
}
