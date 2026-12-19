package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.order.OrderErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** One vendor's part of a customer order: fulfilment, delivery and, later, commission (guide 7.1). */
@Entity
@Table(name = "vendor_orders")
public class VendorOrder extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_order_id", nullable = false, updatable = false)
    private CustomerOrder customerOrder;

    @Column(name = "order_number", nullable = false, updatable = false, length = 24)
    private String orderNumber;

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "vendor_name", updatable = false, length = 120)
    private String vendorName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private VendorOrderStatus status = VendorOrderStatus.AWAITING_ACCEPTANCE;

    @Column(name = "goods_subtotal", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal goodsSubtotal;

    @Column(name = "discount_total", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal discountTotal;

    /** This part's share of the order's delivery when priced by distance; null when the order has one flat charge. */
    @Column(name = "delivery_charge", updatable = false, precision = 12, scale = 2)
    private BigDecimal deliveryCharge;

    @Column(name = "distance_km", updatable = false, precision = 6, scale = 1)
    private BigDecimal distanceKm;

    /** What received returns took off this part (refund due to the customer). */
    @Column(name = "returned_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal returnedAmount = BigDecimal.ZERO.setScale(2);

    @Column(name = "acceptance_due_at", nullable = false)
    private Instant acceptanceDueAt;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "delivery_attempts", nullable = false)
    private int deliveryAttempts;

    @Column(name = "cancelled_by", length = 20)
    private String cancelledBy;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @OneToMany(mappedBy = "vendorOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("productTitle asc, variantName asc")
    private List<OrderItem> items = new ArrayList<>();

    protected VendorOrder() {
    }

    VendorOrder(CustomerOrder customerOrder, String orderNumber, UUID vendorId, String vendorName, List<OrderItem.Line> lines,
                Instant acceptanceDueAt) {
        this.customerOrder = customerOrder;
        this.orderNumber = orderNumber;
        this.vendorId = vendorId;
        this.vendorName = vendorName;
        this.acceptanceDueAt = acceptanceDueAt;
        for (OrderItem.Line line : lines) {
            items.add(new OrderItem(this, line));
        }
        this.goodsSubtotal = items.stream().map(OrderItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        this.discountTotal = items.stream().map(OrderItem::getDiscountShare).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** @return the previous status */
    VendorOrderStatus moveTo(VendorOrderStatus target) {
        if (!status.canMoveTo(target)) {
            throw new BusinessException(OrderErrorCode.INVALID_ORDER_TRANSITION);
        }
        VendorOrderStatus previous = status;
        status = target;
        return previous;
    }

    /** A prepaid order was paid: the store gets its whole time to accept from now. */
    void restartAcceptance(Instant placedAt, Instant now) {
        acceptanceDueAt = now.plus(java.time.Duration.between(placedAt, acceptanceDueAt));
    }

    VendorOrderStatus accept(Instant now) {
        VendorOrderStatus previous = moveTo(VendorOrderStatus.ACCEPTED);
        acceptedAt = now;
        return previous;
    }

    VendorOrderStatus end(VendorOrderStatus target, String by, String reason, Instant now) {
        VendorOrderStatus previous = moveTo(target);
        cancelledBy = by;
        cancelReason = reason;
        cancelledAt = now;
        return previous;
    }

    VendorOrderStatus dispatch(Instant now) {
        VendorOrderStatus previous = moveTo(VendorOrderStatus.DISPATCHED);
        if (dispatchedAt == null) {
            dispatchedAt = now;
        }
        return previous;
    }

    VendorOrderStatus delivered(Instant now) {
        VendorOrderStatus previous = moveTo(VendorOrderStatus.DELIVERED);
        deliveryAttempts++;
        deliveredAt = now;
        items.forEach(item -> item.delivered(now));
        return previous;
    }

    VendorOrderStatus deliveryFailed() {
        VendorOrderStatus previous = moveTo(VendorOrderStatus.DELIVERY_FAILED);
        deliveryAttempts++;
        return previous;
    }

    /** What the customer pays for this part: goods after their discount share. */
    /** What the customer owes for this part: goods after discounts, less received returns. */
    public BigDecimal netAmount() {
        return goodsSubtotal.subtract(discountTotal).subtract(returnedAmount);
    }

    void addReturned(BigDecimal amount) {
        returnedAmount = returnedAmount.add(amount);
    }

    public BigDecimal getReturnedAmount() {
        return returnedAmount;
    }

    public Set<UUID> variantIds() {
        return items.stream().map(OrderItem::getVariantId).collect(Collectors.toUnmodifiableSet());
    }

    public CustomerOrder getCustomerOrder() {
        return customerOrder;
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public String getVendorName() {
        return vendorName;
    }

    public VendorOrderStatus getStatus() {
        return status;
    }

    public BigDecimal getGoodsSubtotal() {
        return goodsSubtotal;
    }

    public BigDecimal getDiscountTotal() {
        return discountTotal;
    }

    public BigDecimal getDeliveryCharge() {
        return deliveryCharge;
    }

    public BigDecimal getDistanceKm() {
        return distanceKm;
    }

    void priceDelivery(BigDecimal charge, BigDecimal km) {
        this.deliveryCharge = charge;
        this.distanceKm = km;
    }

    public Instant getAcceptanceDueAt() {
        return acceptanceDueAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public int getDeliveryAttempts() {
        return deliveryAttempts;
    }

    public String getCancelledBy() {
        return cancelledBy;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public List<OrderItem> getItems() {
        return items;
    }
}
