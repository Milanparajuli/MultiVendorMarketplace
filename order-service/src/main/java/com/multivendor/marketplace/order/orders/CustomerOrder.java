package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.order.address.Address;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What the customer bought and owes: the total, payments, refunds and history (guide 7.1). The vendor orders
 * inside it move independently; this aggregate recomputes its own status and amounts after every change, so they
 * can never disagree.
 */
@Entity
@Table(name = "customer_orders")
public class CustomerOrder extends BaseEntity {

    @Column(name = "order_number", nullable = false, updatable = false, length = 20)
    private String orderNumber;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "checkout_id", nullable = false, updatable = false)
    private UUID checkoutId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CustomerOrderStatus status = CustomerOrderStatus.PLACED;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false, length = 30)
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 30)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;

    @Column(name = "goods_subtotal", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal goodsSubtotal;

    @Column(name = "discount_total", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal discountTotal;

    @Column(name = "delivery_charge", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal deliveryCharge;

    @Column(name = "total_payable", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPayable;

    @Column(name = "verified_paid", nullable = false, precision = 12, scale = 2)
    private BigDecimal verifiedPaid = BigDecimal.ZERO;

    @Column(name = "refunded", nullable = false, precision = 12, scale = 2)
    private BigDecimal refunded = BigDecimal.ZERO;

    @Column(name = "payment_sequence", nullable = false)
    private long paymentSequence;

    @Column(name = "coupon_id", updatable = false)
    private UUID couponId;

    @Column(name = "coupon_code", updatable = false, length = 30)
    private String couponCode;

    @Column(name = "ship_recipient", nullable = false, updatable = false, length = 120)
    private String shipRecipient;

    @Column(name = "ship_phone", nullable = false, updatable = false, length = 16)
    private String shipPhone;

    @Column(name = "ship_province", nullable = false, updatable = false, length = 40)
    private String shipProvince;

    @Column(name = "ship_district", nullable = false, updatable = false, length = 60)
    private String shipDistrict;

    @Column(name = "ship_city", nullable = false, updatable = false, length = 80)
    private String shipCity;

    @Column(name = "ship_area", nullable = false, updatable = false, length = 200)
    private String shipArea;

    @Column(name = "ship_landmark", updatable = false, length = 200)
    private String shipLandmark;

    @Column(name = "ship_latitude", updatable = false, precision = 9, scale = 6)
    private BigDecimal shipLatitude;

    @Column(name = "ship_longitude", updatable = false, precision = 9, scale = 6)
    private BigDecimal shipLongitude;

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;

    @Column(name = "payment_due_at", updatable = false)
    private Instant paymentDueAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @OneToMany(mappedBy = "customerOrder", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("orderNumber asc")
    private List<VendorOrder> vendorOrders = new ArrayList<>();

    protected CustomerOrder() {
    }

    /**
     * @param lines priced lines, discount shares already assigned; grouped into one vendor order per vendor, in
     *              the order the vendors first appear (suffixes -A, -B, ...)
     */
    public CustomerOrder(String orderNumber, UUID customerId, UUID checkoutId, PaymentMethod paymentMethod, Address address,
                         List<OrderItem.Line> lines, BigDecimal deliveryCharge, UUID couponId, String couponCode,
                         Instant now, Instant paymentDueAt, Instant acceptanceDueAt) {
        this.orderNumber = orderNumber;
        this.customerId = customerId;
        this.checkoutId = checkoutId;
        this.paymentMethod = paymentMethod;
        this.deliveryCharge = deliveryCharge;
        this.couponId = couponId;
        this.couponCode = couponCode;
        this.shipRecipient = address.getRecipientName();
        this.shipPhone = address.getPhone();
        this.shipProvince = address.getProvince();
        this.shipDistrict = address.getDistrict();
        this.shipCity = address.getCity();
        this.shipArea = address.getArea();
        this.shipLandmark = address.getLandmark();
        this.shipLatitude = address.getLatitude();
        this.shipLongitude = address.getLongitude();
        this.placedAt = now;
        this.paymentDueAt = paymentDueAt;
        Map<UUID, List<OrderItem.Line>> byVendor = new LinkedHashMap<>();
        for (OrderItem.Line line : lines) {
            byVendor.computeIfAbsent(line.vendorId(), v -> new ArrayList<>()).add(line);
        }
        char suffix = 'A';
        for (List<OrderItem.Line> vendorLines : byVendor.values()) {
            OrderItem.Line first = vendorLines.getFirst();
            vendorOrders.add(new VendorOrder(this, orderNumber + "-" + suffix++, first.vendorId(), first.vendorName(),
                    vendorLines, acceptanceDueAt));
        }
        this.goodsSubtotal = vendorOrders.stream().map(VendorOrder::getGoodsSubtotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        this.discountTotal = vendorOrders.stream().map(VendorOrder::getDiscountTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        recompute(now);
    }

    /**
     * Delivery priced by distance: each store part's own share and distance. The order's delivery stays the sum, fixed
     * once placed like the flat charge, so payment and accounting see one delivery per order.
     */
    public void priceDeliveryByPart(Map<UUID, com.multivendor.marketplace.order.delivery.DeliveryPricer.Part> parts) {
        for (VendorOrder v : vendorOrders) {
            var part = parts.get(v.getVendorId());
            if (part != null) {
                v.priceDelivery(part.charge(), part.distanceKm());
            }
        }
    }

    public BigDecimal getShipLatitude() {
        return shipLatitude;
    }

    public BigDecimal getShipLongitude() {
        return shipLongitude;
    }

    public Optional<VendorOrder> vendorOrder(UUID vendorOrderId) {
        return vendorOrders.stream().filter(v -> v.getId().equals(vendorOrderId)).findFirst();
    }

    /**
     * Applies payment-service's latest totals. Older updates (lower sequence) are ignored.
     *
     * @return true if this update made the order fully paid for the first time
     */
    boolean applyPayments(BigDecimal verified, BigDecimal refundedTotal, long sequence, Instant now) {
        if (sequence <= paymentSequence) {
            return false;
        }
        boolean wasCovered = paymentStatus.coversPayable();
        paymentSequence = sequence;
        verifiedPaid = verified;
        refunded = refundedTotal;
        recompute(now);
        boolean nowCovered = paymentStatus.coversPayable() && status != CustomerOrderStatus.CANCELLED;
        if (nowCovered && !wasCovered && paidAt == null) {
            paidAt = now;
            return true;
        }
        return false;
    }

    /**
     * Totals and statuses from the vendor orders: active goods after discounts, plus delivery unless every part
     * was cancelled before dispatch (a cancelled order owes nothing; guide 7.2).
     */
    void recompute(Instant now) {
        List<VendorOrder> active = vendorOrders.stream().filter(v -> v.getStatus().active()).toList();
        BigDecimal goods = active.stream().map(VendorOrder::netAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        totalPayable = active.isEmpty() ? BigDecimal.ZERO.setScale(2) : goods.add(deliveryCharge);
        status = CustomerOrderStatus.of(vendorOrders.stream().map(VendorOrder::getStatus).toList());
        paymentStatus = PaymentStatus.of(totalPayable, verifiedPaid, refunded);
        if (status == CustomerOrderStatus.CANCELLED && cancelledAt == null) {
            cancelledAt = now;
        }
    }

    void cancelReason(String reason) {
        if (cancelReason == null) {
            cancelReason = reason;
        }
    }

    /** The customer must still pay this much (never negative). */
    public BigDecimal balanceDue() {
        return totalPayable.subtract(verifiedPaid.subtract(refunded)).max(BigDecimal.ZERO);
    }

    /** More has been kept than is owed: this much must be refunded or credited. */
    public BigDecimal refundDue() {
        return verifiedPaid.subtract(refunded).subtract(totalPayable).max(BigDecimal.ZERO);
    }

    /** Stores accept and ship prepaid orders only when fully verified (guide 9.5); cash on delivery at once. */
    public boolean readyToShip() {
        // By the money kept, not the status: after a part was refunded the status is PARTIALLY_REFUNDED though the rest is paid.
        return !paymentMethod.prepaid() || (verifiedPaid.signum() > 0 && verifiedPaid.subtract(refunded).compareTo(totalPayable) >= 0);
    }

    public String getOrderNumber() {
        return orderNumber;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getCheckoutId() {
        return checkoutId;
    }

    public CustomerOrderStatus getStatus() {
        return status;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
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

    public BigDecimal getTotalPayable() {
        return totalPayable;
    }

    public BigDecimal getVerifiedPaid() {
        return verifiedPaid;
    }

    public BigDecimal getRefunded() {
        return refunded;
    }

    public UUID getCouponId() {
        return couponId;
    }

    public String getCouponCode() {
        return couponCode;
    }

    public String getShipRecipient() {
        return shipRecipient;
    }

    public String getShipPhone() {
        return shipPhone;
    }

    public String getShipProvince() {
        return shipProvince;
    }

    public String getShipDistrict() {
        return shipDistrict;
    }

    public String getShipCity() {
        return shipCity;
    }

    public String getShipArea() {
        return shipArea;
    }

    public String getShipLandmark() {
        return shipLandmark;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public Instant getPaymentDueAt() {
        return paymentDueAt;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public List<VendorOrder> getVendorOrders() {
        return vendorOrders;
    }
}
