package com.multivendor.marketplace.order.delivery;

import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What delivery costs for an order. FLAT: the marketplace's flat charge once per order, as before. DISTANCE: each
 * store part on its own, from the store's pickup point to the customer's pin (straight line × road factor), priced
 * by the bands; free once that part's goods reach the free-delivery amount. Calls inventory: never in a transaction.
 */
@Component
public class DeliveryPricer {

    private final DeliverySettings settings;
    private final InventoryClient inventory;
    private final TenantEntitlements entitlements;

    public DeliveryPricer(DeliverySettings settings, InventoryClient inventory, TenantEntitlements entitlements) {
        this.settings = settings;
        this.inventory = inventory;
        this.entitlements = entitlements;
    }

    public enum Issue {
        /** Distance pricing, and the address has no pin (or none chosen yet): the charge is not known. */
        NEEDS_LOCATION,
        /** Farther than the last band: this store cannot deliver there. */
        OUT_OF_AREA
    }

    /**
     * @param charge     null while not known (see issue)
     * @param distanceKm road distance; null for flat pricing or a store not yet on the map (flat charge applies)
     */
    public record Part(BigDecimal charge, BigDecimal distanceKm, Issue issue) {
    }

    /**
     * @param total  the order's delivery: the flat charge, or the sum of the parts' (zero while unknown)
     * @param parts  per store; empty for flat pricing
     */
    public record Delivery(DeliverySettings.Mode mode, BigDecimal total, Map<UUID, Part> parts) {

        public boolean has(Issue issue) {
            return parts.values().stream().anyMatch(p -> p.issue() == issue);
        }
    }

    /**
     * @param goodsByVendor each store's goods after discount, in the order the stores appear
     * @param destination   the customer's pin; null when no address is chosen yet or it has no pin
     */
    public Delivery price(Map<UUID, BigDecimal> goodsByVendor, GeoPoint destination) {
        BigDecimal zero = BigDecimal.ZERO.setScale(2);
        if (goodsByVendor.isEmpty()) {
            return new Delivery(DeliverySettings.Mode.FLAT, zero, Map.of());
        }
        DeliverySettings.Settings s = settings.current();
        BigDecimal flat = entitlements.money(Setting.ORDER_DELIVERY_CHARGE);
        if (s.mode() == DeliverySettings.Mode.FLAT) {
            return new Delivery(s.mode(), flat, Map.of());
        }
        Map<UUID, GeoPoint> pickups = destination == null ? Map.of()
                : InternalResponses.data(inventory.pickupPoints(List.copyOf(goodsByVendor.keySet()))).stream()
                .collect(Collectors.toMap(InventoryClient.PickupPoint::vendorId, p -> new GeoPoint(p.latitude(), p.longitude()),
                        (a, b) -> a));
        Map<UUID, Part> parts = new LinkedHashMap<>();
        for (var e : goodsByVendor.entrySet()) {
            parts.put(e.getKey(), part(s, flat, e.getValue(), destination, pickups.get(e.getKey())));
        }
        BigDecimal total = parts.values().stream().map(Part::charge).filter(java.util.Objects::nonNull).reduce(zero, BigDecimal::add);
        return new Delivery(s.mode(), total, parts);
    }

    static Part part(DeliverySettings.Settings s, BigDecimal flat, BigDecimal goods, GeoPoint destination, GeoPoint pickup) {
        boolean free = s.freeOver() != null && goods.compareTo(s.freeOver()) >= 0;
        if (destination == null) {
            return new Part(free ? BigDecimal.ZERO.setScale(2) : null, null, free ? null : Issue.NEEDS_LOCATION);
        }
        if (pickup == null) {
            // The store has not put a warehouse on the map yet: the flat charge, so the customer can still order.
            return new Part(free ? BigDecimal.ZERO.setScale(2) : flat, null, null);
        }
        BigDecimal km = BigDecimal.valueOf(pickup.kmTo(destination)).multiply(s.roadFactor()).setScale(1, RoundingMode.HALF_UP);
        BigDecimal charge = s.chargeFor(km);
        if (charge == null) {
            return new Part(null, km, Issue.OUT_OF_AREA);
        }
        return new Part(free ? BigDecimal.ZERO.setScale(2) : charge, km, null);
    }

    /** For callers that only need the vendor ids in order. */
    public static Map<UUID, BigDecimal> goodsByVendor(List<com.multivendor.marketplace.order.orders.OrderItem.Line> priced) {
        Map<UUID, BigDecimal> goods = new LinkedHashMap<>();
        priced.forEach(l -> goods.merge(l.vendorId(), l.lineTotal().subtract(l.discountShare()), BigDecimal::add));
        return goods;
    }
}
