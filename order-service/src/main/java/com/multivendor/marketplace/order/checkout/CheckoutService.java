package com.multivendor.marketplace.order.checkout;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.order.address.Address;
import com.multivendor.marketplace.order.address.AddressService;
import com.multivendor.marketplace.order.cart.CartService;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.client.PaymentClient;
import com.multivendor.marketplace.order.config.OrderProperties;
import com.multivendor.marketplace.order.coupon.CouponService;
import com.multivendor.marketplace.order.event.OrderEvents;
import com.multivendor.marketplace.order.orders.CustomerOrder;
import com.multivendor.marketplace.order.orders.CustomerOrderRepository;
import com.multivendor.marketplace.order.orders.OrderItem;
import com.multivendor.marketplace.order.orders.OrderWorkflow;
import com.multivendor.marketplace.order.orders.PaymentMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns the cart into one customer order and one vendor order per store (guide 6.6).
 *
 * <p>Order of work: price the cart; refuse if anything is unavailable or the total differs from what the customer
 * confirmed; hold the stock in inventory (all or nothing); then, in one transaction, save the order, redeem the
 * coupon, empty the ordered lines from the cart and publish the event. If that transaction fails, the hold is
 * released through the outbox. Submitting the same checkout id again returns the existing order.
 */
@Service
public class CheckoutService {

    private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);
    static final int MAX_VENDORS = 20;

    private final CartService cart;
    private final AddressService addresses;
    private final Pricing pricing;
    private final InventoryClient inventory;
    private final PaymentClient payments;
    private final CustomerOrderRepository orders;
    private final org.springframework.jdbc.core.simple.JdbcClient jdbc;
    private final com.multivendor.marketplace.shared.kernel.vendor.VendorAccess vendorAccess;
    private final com.multivendor.marketplace.order.orders.OrderNumbers orderNumbers;
    private final CouponService coupons;
    private final OrderWorkflow workflow;
    private final OrderEvents events;
    private final OrderProperties properties;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements;
    private final com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;
    private final DailyOrderLimit dailyLimit;

    public CheckoutService(CartService cart, AddressService addresses, Pricing pricing, InventoryClient inventory, PaymentClient payments,
                           CustomerOrderRepository orders, org.springframework.jdbc.core.simple.JdbcClient jdbc,
                           com.multivendor.marketplace.shared.kernel.vendor.VendorAccess vendorAccess,
                           com.multivendor.marketplace.order.orders.OrderNumbers orderNumbers, CouponService coupons, OrderWorkflow workflow, OrderEvents events,
                           OrderProperties properties, Clock clock, PlatformTransactionManager transactionManager,
                           com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements, com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas,
                           DailyOrderLimit dailyLimit) {
        this.entitlements = entitlements;
        this.quotas = quotas;
        this.dailyLimit = dailyLimit;
        this.cart = cart;
        this.addresses = addresses;
        this.pricing = pricing;
        this.inventory = inventory;
        this.payments = payments;
        this.orders = orders;
        this.jdbc = jdbc;
        this.vendorAccess = vendorAccess;
        this.orderNumbers = orderNumbers;
        this.coupons = coupons;
        this.workflow = workflow;
        this.events = events;
        this.properties = properties;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** @param addressId the address chosen so far, or null: delivery priced by distance needs its pin */
    public Pricing.Quote preview(String couponCode, UUID addressId) {
        UUID customerId = CurrentUser.require().id();
        var destination = addressId == null ? null : addresses.own(addressId, customerId).location();
        List<CartService.CartLine> lines = cart.lines(customerId);
        if (lines.isEmpty()) {
            throw new BusinessException(OrderErrorCode.CART_EMPTY);
        }
        return pricing.quote(customerId, lines, couponCode, destination);
    }

    public Placed place(UUID checkoutId, UUID addressId, String couponCode, PaymentMethod method, BigDecimal expectedTotal) {
        UUID customerId = CurrentUser.require().id();
        var existing = orders.findByCustomerIdAndCheckoutId(customerId, checkoutId);
        if (existing.isPresent()) {
            return new Placed(existing.get().getId(), false);
        }
        // The marketplace's plan decides which payment methods it offers.
        entitlements.require(method.feature());
        // Prepaid methods must also be set up, or the customer would have an order with no way to pay it.
        if (method.prepaid() && !InternalResponses.data(payments.methods()).contains(method.name())) {
            throw new BusinessException(OrderErrorCode.PAYMENT_METHOD_UNAVAILABLE);
        }
        Address address = addresses.own(addressId, customerId);
        List<CartService.CartLine> lines = cart.lines(customerId);
        if (lines.isEmpty()) {
            throw new BusinessException(OrderErrorCode.CART_EMPTY);
        }
        Pricing.Quote quote = pricing.quote(customerId, lines, couponCode, address.location());
        if (quote.delivery().has(com.multivendor.marketplace.order.delivery.DeliveryPricer.Issue.NEEDS_LOCATION)) {
            throw new BusinessException(OrderErrorCode.ADDRESS_LOCATION_REQUIRED);
        }
        if (quote.delivery().has(com.multivendor.marketplace.order.delivery.DeliveryPricer.Issue.OUT_OF_AREA)) {
            throw new BusinessException(OrderErrorCode.DELIVERY_OUT_OF_AREA);
        }
        if (quote.has(Pricing.Issue.UNAVAILABLE)) {
            throw new BusinessException(OrderErrorCode.PRODUCT_UNAVAILABLE);
        }
        if (quote.has(Pricing.Issue.INSUFFICIENT_STOCK)) {
            throw outOfStock(quote);
        }
        if (quote.byVendor().size() > MAX_VENDORS) {
            throw new BusinessException(OrderErrorCode.TOO_MANY_VENDORS);
        }
        if (expectedTotal.compareTo(quote.total()) != 0) {
            throw new BusinessException(OrderErrorCode.PRICE_CHANGED);
        }

        // Guide 15.3: a store's own members buying from it is allowed but flagged for the risk report.
        java.util.Set<UUID> ownStores = ownStores(quote);
        String number = orderNumbers.next();
        Instant now = clock.instant();
        // The marketplace's own rules, read once so this order is decided with one consistent set.
        com.multivendor.marketplace.shared.kernel.tenant.Entitlements rules = entitlements.current();
        Instant paymentDue = method.prepaid() ? now.plus(rules.duration(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_PAYMENT_WINDOW)) : null;
        Instant holdUntil = paymentDue == null ? null : paymentDue.plus(rules.duration(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_RESERVATION_GRACE));
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        quote.priced().forEach(l -> quantities.merge(l.variantId(), l.quantity(), Integer::sum));
        try {
            InternalResponses.data(inventory.reserve(new InventoryClient.ReserveRequest(number, holdUntil,
                    quantities.entrySet().stream().map(e -> new InventoryClient.Line(e.getKey(), e.getValue())).toList())));
        } catch (BusinessException ex) {
            if (!OrderErrorCode.INSUFFICIENT_STOCK.code().equals(ex.getErrorCode().code())) {
                throw ex;
            }
            // Someone else took the units between the quote and the row lock: price again to name what ran out.
            Pricing.Quote now2 = pricing.quote(customerId, lines, couponCode, address.location());
            throw now2.has(Pricing.Issue.INSUFFICIENT_STOCK) ? outOfStock(now2) : ex;
        }

        try {
            UUID orderId = tx.execute(status -> {
                CustomerOrder order = new CustomerOrder(number, customerId, checkoutId, method, address, quote.priced(),
                        quote.deliveryCharge(), quote.coupon() == null ? null : quote.coupon().couponId(),
                        quote.coupon() == null ? null : quote.coupon().code(), now, paymentDue,
                        now.plus(rules.duration(com.multivendor.marketplace.shared.kernel.tenant.Setting.ORDER_ACCEPTANCE_WINDOW)));
                order.priceDeliveryByPart(quote.delivery().parts());
                quotas.claim(com.multivendor.marketplace.shared.kernel.tenant.Quota.ORDERS_PER_MONTH);
                dailyLimit.claim();
                orders.saveAndFlush(order);
                if (!ownStores.isEmpty()) {
                    jdbc.sql("update vendor_orders set self_purchase = true where customer_order_id = :o and vendor_id in (:v)")
                            .param("o", order.getId()).param("v", ownStores).update();
                }
                for (var applied : quote.redemptions()) {
                    coupons.redeem(applied.couponId(), customerId, order.getId(), quote.subtotal(), applied.discount());
                }
                cart.removeOrdered(customerId, quote.priced().stream().map(OrderItem.Line::variantId).toList());
                workflow.placed(order, customerId.toString());
                return order.getId();
            });
            return new Placed(orderId, true);
        } catch (RuntimeException ex) {
            abandon(number);
            if (ex instanceof DataIntegrityViolationException) {
                // The same checkout was submitted twice at once and the other request won.
                var winner = orders.findByCustomerIdAndCheckoutId(customerId, checkoutId);
                if (winner.isPresent()) {
                    return new Placed(winner.get().getId(), false);
                }
            }
            throw ex;
        }
    }

    private java.util.Set<UUID> ownStores(Pricing.Quote quote) {
        var user = CurrentUser.require();
        java.util.Set<UUID> own = new java.util.HashSet<>();
        if (!user.hasAnyRole(com.multivendor.marketplace.shared.kernel.security.Role.VENDOR_OWNER,
                com.multivendor.marketplace.shared.kernel.security.Role.VENDOR_STAFF)) {
            return own;
        }
        for (UUID vendorId : quote.byVendor().keySet()) {
            try {
                vendorAccess.requireNotMember(vendorId);
            } catch (BusinessException ex) {
                if ("CONFLICT_OF_INTEREST".equals(ex.getErrorCode().code())) {
                    own.add(vendorId);
                }
            }
        }
        return own;
    }

    /** Says which items ran out and what is left, so the customer knows what to change. */
    private static BusinessException outOfStock(Pricing.Quote quote) {
        String message = quote.lines().stream()
                .filter(l -> l.issue() == Pricing.Issue.INSUFFICIENT_STOCK)
                .map(l -> l.available() <= 0 ? l.snapshot().productTitle() + " is out of stock."
                        : "Only " + l.available() + " of " + l.snapshot().productTitle() + " left. Please lower the quantity.")
                .collect(java.util.stream.Collectors.joining(" "));
        return new BusinessException(OrderErrorCode.INSUFFICIENT_STOCK, message, java.util.List.of());
    }

    private void abandon(String reference) {
        try {
            tx.executeWithoutResult(status -> events.checkoutAbandoned(reference));
        } catch (RuntimeException ex) {
            // The hold still expires on its own for prepaid orders; log loudly for cash on delivery.
            log.error("Could not schedule the release of stock held for {}; release it in inventory", reference, ex);
        }
    }

    /** @param created false when this checkout had already been placed */
    public record Placed(UUID orderId, boolean created) {
    }
}
