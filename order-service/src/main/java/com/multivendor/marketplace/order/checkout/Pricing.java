package com.multivendor.marketplace.order.checkout;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.order.cart.CartService.CartLine;
import com.multivendor.marketplace.order.client.CatalogClient;
import com.multivendor.marketplace.order.client.CatalogClient.VariantSnapshot;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.config.OrderProperties;
import com.multivendor.marketplace.order.coupon.CouponService;
import com.multivendor.marketplace.order.orders.DiscountSplit;
import com.multivendor.marketplace.order.orders.OrderItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Prices a cart with current catalogue prices, current stock and an optional coupon (guide 6.3-6.5). The checkout
 * summary and the order are built from the same quote, so what the customer sees is what they are charged.
 */
@Component
public class Pricing {

    private final CatalogClient catalog;
    private final InventoryClient inventory;
    private final CouponService coupons;
    private final OrderProperties properties;

    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;
    private final com.multivendor.marketplace.order.delivery.DeliveryPricer deliveryPricer;

    public Pricing(CatalogClient catalog, InventoryClient inventory, CouponService coupons, OrderProperties properties,
                   com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements,
                   com.multivendor.marketplace.order.delivery.DeliveryPricer deliveryPricer) {
        this.entitlements = entitlements;
        this.deliveryPricer = deliveryPricer;
        this.catalog = catalog;
        this.inventory = inventory;
        this.coupons = coupons;
        this.properties = properties;
    }

    /** Without a destination: distance-priced delivery is not known yet (the cart, a checkout before an address). */
    public Quote quote(UUID customerId, List<CartLine> cart, String couponCode) {
        return quote(customerId, cart, couponCode, null);
    }

    /** @param destination the customer's pin; null if none chosen or the address is not on the map */
    public Quote quote(UUID customerId, List<CartLine> cart, String couponCode, com.multivendor.marketplace.order.delivery.GeoPoint destination) {
        List<UUID> ids = cart.stream().map(CartLine::variantId).toList();
        Map<UUID, VariantSnapshot> snapshots = InternalResponses.data(catalog.snapshots(ids)).stream()
                .collect(Collectors.toMap(VariantSnapshot::variantId, Function.identity()));
        Map<UUID, Integer> available = InternalResponses.data(inventory.availability(ids)).stream()
                .collect(Collectors.toMap(InventoryClient.Availability::variantId, InventoryClient.Availability::available));

        List<QuoteLine> lines = new ArrayList<>();
        for (CartLine c : cart) {
            VariantSnapshot s = snapshots.get(c.variantId());
            int stock = available.getOrDefault(c.variantId(), 0);
            if (s == null || !s.sellable()) {
                lines.add(new QuoteLine(c.variantId(), s, c.quantity(), c.priceAtAdd(), Issue.UNAVAILABLE, stock));
            } else if (stock < c.quantity()) {
                lines.add(new QuoteLine(c.variantId(), s, c.quantity(), c.priceAtAdd(), Issue.INSUFFICIENT_STOCK, stock));
            } else {
                Issue issue = s.price().compareTo(c.priceAtAdd()) != 0 ? Issue.PRICE_CHANGED : null;
                lines.add(new QuoteLine(c.variantId(), s, c.quantity(), c.priceAtAdd(), issue, stock));
            }
        }
        List<QuoteLine> billable = lines.stream().filter(QuoteLine::billable).toList();
        BigDecimal subtotal = billable.stream().map(QuoteLine::lineTotal).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);

        CouponService.Applied coupon = null;
        BigDecimal discount = BigDecimal.ZERO.setScale(2);
        if (couponCode != null && !couponCode.isBlank()) {
            entitlements.require(com.multivendor.marketplace.shared.kernel.tenant.Feature.COUPONS);
        }
        if (couponCode != null && !couponCode.isBlank() && subtotal.signum() > 0) {
            coupon = coupons.check(couponCode, customerId, subtotal);
            discount = coupon.discount();
        } else if (customerId != null && subtotal.signum() > 0
                && entitlements.has(com.multivendor.marketplace.shared.kernel.tenant.Feature.COUPONS)) {
            // No code typed: the best automatic offer this customer qualifies for, if any.
            coupon = coupons.bestAutomatic(customerId, subtotal);
            discount = coupon == null ? discount : coupon.discount();
        }
        List<OrderItem.Line> priced = new ArrayList<>();
        if (!billable.isEmpty()) {
            List<BigDecimal> shares = DiscountSplit.split(discount, billable.stream().map(QuoteLine::lineTotal).toList());
            for (int i = 0; i < billable.size(); i++) {
                QuoteLine q = billable.get(i);
                VariantSnapshot s = q.snapshot();
                priced.add(new OrderItem.Line(s.variantId(), s.productId(), s.vendorId(), s.vendorName(), s.sku(), s.productTitle(),
                        s.variantName(), s.imageUrl(), s.price(), q.quantity(), shares.get(i), s.commissionRateBps(), s.returnWindowDays(),
                        s.categoryId()));
            }
        }
        var deliveries = deliveryPricer.price(com.multivendor.marketplace.order.delivery.DeliveryPricer.goodsByVendor(priced), destination);
        BigDecimal delivery = priced.isEmpty() ? BigDecimal.ZERO.setScale(2) : deliveries.total();
        BigDecimal total = subtotal.subtract(discount).add(delivery);
        return new Quote(lines, priced, subtotal, discount, delivery, total, coupon, deliveries);
    }

    public enum Issue {
        /** Removed, hidden, or the store is not active. */
        UNAVAILABLE,
        /** Fewer units available than in the cart. */
        INSUFFICIENT_STOCK,
        /** The price changed since the item was added; the new price applies. */
        PRICE_CHANGED
    }

    public record QuoteLine(UUID variantId, VariantSnapshot snapshot, int quantity, BigDecimal priceAtAdd, Issue issue, int available) {

        boolean billable() {
            return issue == null || issue == Issue.PRICE_CHANGED;
        }

        BigDecimal lineTotal() {
            return snapshot.price().multiply(BigDecimal.valueOf(quantity));
        }
    }

    /** @param priced the lines that can be ordered, with their discount shares */
    public record Quote(List<QuoteLine> lines, List<OrderItem.Line> priced, BigDecimal subtotal, BigDecimal discount,
                        BigDecimal deliveryCharge, BigDecimal total, CouponService.Applied coupon,
                        com.multivendor.marketplace.order.delivery.DeliveryPricer.Delivery delivery) {

        public boolean blocked() {
            return lines.stream().anyMatch(l -> !l.billable());
        }

        public boolean has(Issue issue) {
            return lines.stream().anyMatch(l -> l.issue() == issue);
        }

        public Map<UUID, List<OrderItem.Line>> byVendor() {
            Map<UUID, List<OrderItem.Line>> groups = new LinkedHashMap<>();
            priced.forEach(l -> groups.computeIfAbsent(l.vendorId(), v -> new ArrayList<>()).add(l));
            return groups;
        }
    }
}
