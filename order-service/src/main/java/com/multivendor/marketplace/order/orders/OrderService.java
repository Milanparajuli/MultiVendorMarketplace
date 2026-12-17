package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.orders.OrderViews.CustomerOrderView;
import com.multivendor.marketplace.order.orders.OrderViews.HistoryEntry;
import com.multivendor.marketplace.order.orders.OrderViews.PaymentTerms;
import com.multivendor.marketplace.order.orders.OrderViews.SaleView;
import com.multivendor.marketplace.order.orders.OrderWorkflow.DeliveryRecord;
import com.multivendor.marketplace.order.orders.OrderWorkflow.Party;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What each party may do with an order. Customers act on their own orders; vendors on their own part, with
 * MANAGE_ORDERS (checked with vendor-service before any transaction); staff on any order. Every change goes
 * through {@link OrderWorkflow}. Concurrent changes to the same order fail with CONCURRENT_MODIFICATION.
 */
@Service
public class OrderService {

    public static final String PERMISSION = "MANAGE_ORDERS";
    public static final String VIEW = "VIEW_ORDERS";
    public static final String RETURNS = "MANAGE_RETURNS";

    private final CustomerOrderRepository orders;
    private final OrderWorkflow workflow;
    private final VendorAccess access;
    private final JdbcClient jdbc;
    private final com.multivendor.marketplace.order.query.OrderQueryMapper queryMapper;
    private final TransactionTemplate tx;

    public OrderService(CustomerOrderRepository orders, OrderWorkflow workflow, VendorAccess access, JdbcClient jdbc,
                        PlatformTransactionManager transactionManager,
                        com.multivendor.marketplace.order.query.OrderQueryMapper queryMapper) {
        this.queryMapper = queryMapper;
        this.orders = orders;
        this.workflow = workflow;
        this.access = access;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
    }

    // ---- customer -----------------------------------------------------------------------------------------

    public CustomerOrderView mine(UUID orderId) {
        UUID customerId = CurrentUser.require().id();
        return inTx(() -> customerView(own(orderId, customerId), false));
    }

    /** Cancels every part not yet dispatched (guide 7.4). Fails if any part has already left the vendor. */
    public CustomerOrderView cancel(UUID orderId, String reason) {
        UUID customerId = CurrentUser.require().id();
        return inTx(() -> {
            CustomerOrder order = own(orderId, customerId);
            List<VendorOrder> parts = order.getVendorOrders().stream().filter(v -> v.getStatus().active()).toList();
            if (parts.isEmpty() || parts.stream().anyMatch(v -> !v.getStatus().beforeDispatch())) {
                throw new BusinessException(OrderErrorCode.ORDER_NOT_CANCELLABLE);
            }
            workflow.end(order, parts, VendorOrderStatus.CANCELLED, Party.CUSTOMER, reason, customerId.toString());
            return customerView(order, false);
        });
    }

    /** Cancels one store's part, before it is dispatched. */
    public CustomerOrderView cancelPart(UUID orderId, UUID vendorOrderId, String reason) {
        UUID customerId = CurrentUser.require().id();
        return inTx(() -> {
            CustomerOrder order = own(orderId, customerId);
            VendorOrder part = part(order, vendorOrderId);
            if (!part.getStatus().beforeDispatch()) {
                throw new BusinessException(OrderErrorCode.ORDER_NOT_CANCELLABLE);
            }
            workflow.end(order, List.of(part), VendorOrderStatus.CANCELLED, Party.CUSTOMER, reason, customerId.toString());
            return customerView(order, false);
        });
    }

    // ---- vendor -------------------------------------------------------------------------------------------

    public SaleView sale(UUID vendorId, UUID vendorOrderId) {
        access.require(vendorId, VIEW);
        return inTx(() -> saleView(vendorPart(vendorId, vendorOrderId)));
    }

    public SaleView accept(UUID vendorId, UUID vendorOrderId) {
        UUID actor = access.require(vendorId, PERMISSION);
        return inTx(() -> {
            VendorOrder part = vendorPart(vendorId, vendorOrderId);
            workflow.accept(part, actor.toString());
            return saleView(part);
        });
    }

    /** The vendor cannot fulfil its part: only that part is cancelled and its stock released (guide 7.2). */
    public SaleView reject(UUID vendorId, UUID vendorOrderId, String reason) {
        UUID actor = access.require(vendorId, PERMISSION);
        return inTx(() -> {
            VendorOrder part = vendorPart(vendorId, vendorOrderId);
            if (part.getStatus() != VendorOrderStatus.AWAITING_ACCEPTANCE) {
                throw new BusinessException(OrderErrorCode.INVALID_ORDER_TRANSITION);
            }
            workflow.end(part.getCustomerOrder(), List.of(part), VendorOrderStatus.REJECTED, Party.VENDOR, reason, actor.toString());
            return saleView(part);
        });
    }

    /** Hands the parcel to the courier. Prepaid orders must be fully paid first (guide 9.5). */
    public SaleView dispatch(UUID vendorId, UUID vendorOrderId) {
        UUID actor = access.require(vendorId, PERMISSION);
        return inTx(() -> {
            VendorOrder part = vendorPart(vendorId, vendorOrderId);
            if (part.getStatus() != VendorOrderStatus.ACCEPTED) {
                throw new BusinessException(OrderErrorCode.INVALID_ORDER_TRANSITION);
            }
            workflow.dispatch(part, actor.toString());
            return saleView(part);
        });
    }

    private SaleView saleView(VendorOrder part) {
        return SaleView.of(part, queryMapper.earnings(part.getId()));
    }

    // ---- staff --------------------------------------------------------------------------------------------

    public CustomerOrderView anyOrder(UUID orderId) {
        return inTx(() -> customerView(load(orderId), true));
    }

    /** Staff cancel parts not yet dispatched (all of them when {@code vendorOrderId} is null). */
    public CustomerOrderView staffCancel(UUID orderId, UUID vendorOrderId, String reason) {
        String actor = CurrentUser.require().id().toString();
        return inTx(() -> {
            CustomerOrder order = load(orderId);
            List<VendorOrder> parts = vendorOrderId == null
                    ? order.getVendorOrders().stream().filter(v -> v.getStatus().active()).toList()
                    : List.of(part(order, vendorOrderId));
            if (parts.isEmpty() || parts.stream().anyMatch(v -> !v.getStatus().beforeDispatch())) {
                throw new BusinessException(OrderErrorCode.ORDER_NOT_CANCELLABLE);
            }
            workflow.end(order, parts, VendorOrderStatus.CANCELLED, Party.STAFF, reason, actor);
            return customerView(order, true);
        });
    }

    /** Delivery with proof (guide 8.4); starts the return window. */
    public CustomerOrderView delivered(UUID vendorOrderId, DeliveryRecord record) {
        return staffOnPart(vendorOrderId, (part, actor) -> workflow.delivered(part, record, actor));
    }

    /** A failed attempt with its reason and who bears the cost (guide 8.5). */
    public CustomerOrderView deliveryFailed(UUID vendorOrderId, DeliveryRecord record) {
        return staffOnPart(vendorOrderId, (part, actor) -> workflow.deliveryFailed(part, record, actor));
    }

    /** The courier tries again after a failed attempt. */
    public CustomerOrderView reattempt(UUID vendorOrderId) {
        return staffOnPart(vendorOrderId, (part, actor) -> {
            if (part.getStatus() != VendorOrderStatus.DELIVERY_FAILED) {
                throw new BusinessException(OrderErrorCode.INVALID_ORDER_TRANSITION);
            }
            workflow.dispatch(part, actor);
        });
    }

    /**
     * After failed delivery the goods go back to the vendor and this part is cancelled; the customer no longer owes
     * it. The vendor inspects the goods and restocks what is resaleable (guide 8.5).
     */
    public CustomerOrderView returnedToVendor(UUID vendorOrderId, String reason) {
        return staffOnPart(vendorOrderId, (part, actor) -> {
            if (part.getStatus() != VendorOrderStatus.DELIVERY_FAILED) {
                throw new BusinessException(OrderErrorCode.INVALID_ORDER_TRANSITION);
            }
            workflow.end(part.getCustomerOrder(), List.of(part), VendorOrderStatus.CANCELLED, Party.STAFF, reason, actor);
        });
    }

    // ---- services -----------------------------------------------------------------------------------------

    public PaymentTerms paymentTerms(UUID orderId) {
        return inTx(() -> {
            CustomerOrder o = load(orderId);
            return new PaymentTerms(o.getId(), o.getOrderNumber(), o.getCustomerId(), o.getStatus(), o.getPaymentMethod(),
                    o.getTotalPayable(), o.getVerifiedPaid(), o.getRefunded(), o.balanceDue(), o.getPaymentDueAt());
        });
    }

    /** Applies payment-service's totals for an order; stale updates are ignored. Joins the event's transaction if there is one. */
    public void paymentsChanged(UUID orderId, BigDecimal verified, BigDecimal refunded, long sequence) {
        inTx(() -> {
            orders.findById(orderId).ifPresent(order -> workflow.paymentsChanged(order, verified, refunded, sequence));
            return null;
        });
    }

    // ---- helpers ------------------------------------------------------------------------------------------

    private CustomerOrderView staffOnPart(UUID vendorOrderId, PartAction action) {
        String actor = CurrentUser.require().id().toString();
        return inTx(() -> {
            UUID orderId = orders.findIdByVendorOrderId(vendorOrderId)
                    .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
            CustomerOrder order = load(orderId);
            action.apply(part(order, vendorOrderId), actor);
            return customerView(order, true);
        });
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return tx.execute(status -> work.get());
    }

    private CustomerOrder own(UUID orderId, UUID customerId) {
        return orders.findByIdAndCustomerId(orderId, customerId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    private CustomerOrder load(UUID orderId) {
        return orders.findById(orderId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    private static VendorOrder part(CustomerOrder order, UUID vendorOrderId) {
        return order.vendorOrder(vendorOrderId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    /** Another vendor's part is simply not found. */
    private VendorOrder vendorPart(UUID vendorId, UUID vendorOrderId) {
        UUID orderId = orders.findIdByVendorOrderId(vendorOrderId).orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        VendorOrder part = part(load(orderId), vendorOrderId);
        if (!part.getVendorId().equals(vendorId)) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return part;
    }

    private CustomerOrderView customerView(CustomerOrder order, boolean staff) {
        return CustomerOrderView.of(order, staff, staff ? history(order.getId()) : List.of());
    }

    private List<HistoryEntry> history(UUID orderId) {
        return jdbc.sql("""
                        select v.order_number, h.from_status, h.to_status, h.actor, h.reason, h.occurred_at
                        from order_status_history h left join vendor_orders v on v.id = h.vendor_order_id
                        where h.customer_order_id = :id order by h.occurred_at, h.id
                        """)
                .param("id", orderId)
                .query((rs, n) -> new HistoryEntry(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getTimestamp(6).toInstant()))
                .list();
    }

    @FunctionalInterface
    private interface PartAction {
        void apply(VendorOrder part, String actor);
    }

}
