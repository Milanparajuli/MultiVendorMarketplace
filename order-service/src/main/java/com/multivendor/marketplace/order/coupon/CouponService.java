package com.multivendor.marketplace.order.coupon;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.order.OrderErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Coupon administration, validation at checkout, and redemption with its limits. */
@Service
@RequiredArgsConstructor
public class CouponService {

    private final CouponRepository coupons;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public static String normalize(String code) {
        return code == null ? null : code.strip().toUpperCase(Locale.ROOT);
    }

    @Transactional
    public Coupon create(String code, Coupon.Terms terms) {
        String normalized = normalize(code);
        validateTerms(terms);
        if (coupons.existsByCode(normalized)) {
            throw new BusinessException(OrderErrorCode.COUPON_CODE_TAKEN);
        }
        Coupon coupon = coupons.save(new Coupon(normalized, terms));
        audit.record("COUPON_CREATED", "COUPON", coupon.getId(), Map.of("code", normalized));
        return coupon;
    }

    @Transactional
    public Coupon update(UUID id, Coupon.Terms terms) {
        validateTerms(terms);
        Coupon coupon = coupons.findById(id).orElseThrow(() -> new BusinessException(OrderErrorCode.COUPON_NOT_FOUND));
        coupon.update(terms);
        audit.record("COUPON_UPDATED", "COUPON", id, Map.of("active", terms.active()));
        return coupon;
    }

    @Transactional(readOnly = true)
    public List<Coupon> list() {
        return coupons.findAllByOrderByCreatedAtDesc();
    }

    /**
     * Checks a coupon for a customer and subtotal without changing anything (preview, and before stock is held).
     *
     * @return the discount in whole rupees
     */
    @Transactional(readOnly = true)
    public Applied check(String code, UUID customerId, BigDecimal subtotal) {
        Coupon coupon = coupons.findByCode(normalize(code)).orElseThrow(() -> new BusinessException(OrderErrorCode.COUPON_NOT_FOUND));
        verify(coupon, customerId, subtotal, null);
        return new Applied(coupon.getId(), coupon.getCode(), coupon.discountFor(subtotal), coupon.isAutomatic());
    }

    /**
     * The largest automatic offer this customer qualifies for on this subtotal, or null. Nothing is changed.
     */
    @Transactional(readOnly = true)
    public Applied bestAutomatic(UUID customerId, BigDecimal subtotal) {
        Applied best = null;
        for (Coupon coupon : coupons.findAutomatic(clock.instant())) {
            if (coupon.isEveryItem()) {
                continue;
            }
            try {
                verify(coupon, customerId, subtotal, null);
            } catch (BusinessException notThisOne) {
                continue;
            }
            BigDecimal discount = coupon.discountFor(subtotal);
            if (discount.signum() > 0 && (best == null || discount.compareTo(best.discount()) > 0)) {
                best = new Applied(coupon.getId(), coupon.getCode(), discount, true);
            }
        }
        return best;
    }

    /** Festival discounts running now. */
    @Transactional(readOnly = true)
    public List<Coupon> runningSales() {
        return coupons.findAutomatic(clock.instant()).stream().filter(Coupon::isEveryItem).toList();
    }

    /** Whether this code names a festival discount, which applies by itself. */
    @Transactional(readOnly = true)
    public boolean isSale(String code) {
        return coupons.findByCode(normalize(code)).map(Coupon::isEveryItem).orElse(false);
    }

    /** Automatic offers running now, for the storefront to advertise. */
    @Transactional(readOnly = true)
    public List<Coupon> runningOffers() {
        return coupons.findAutomatic(clock.instant()).stream().filter(c -> !c.isExhausted()).toList();
    }

    /** Re-checks under a row lock and records the use. Runs inside the order's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void redeem(UUID couponId, UUID customerId, UUID orderId, BigDecimal subtotal, BigDecimal discount) {
        Coupon coupon = coupons.lockById(couponId).orElseThrow(() -> new BusinessException(OrderErrorCode.COUPON_NOT_FOUND));
        // After the lock, so of two first orders racing for the same coupon the second sees the first.
        verify(coupon, customerId, subtotal, orderId);
        // A festival discount is worked out line by line; the order's expected total has already checked it.
        if (!coupon.isEveryItem() && coupon.discountFor(subtotal).compareTo(discount) != 0) {
            throw new BusinessException(OrderErrorCode.PRICE_CHANGED);
        }
        coupon.redeemed();
        jdbc.sql("""
                        insert into coupon_redemptions (coupon_id, customer_order_id, customer_id, amount, redeemed_at)
                        values (:coupon, :order, :customer, :amount, :now)
                        """)
                .param("coupon", couponId).param("order", orderId).param("customer", customerId).param("amount", discount)
                .param("now", Timestamp.from(clock.instant()))
                .update();
    }

    /** The whole order was cancelled: the customer may use the coupon again. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(UUID couponId, UUID orderId) {
        // An order with several festival discounts has one redemption for each.
        List<UUID> used = jdbc.sql("delete from coupon_redemptions where customer_order_id = :order returning coupon_id")
                .param("order", orderId).query(UUID.class).list();
        used.forEach(id -> coupons.lockById(id).ifPresent(Coupon::unredeemed));
    }

    /** @param placingOrderId the order being placed, which does not count as an earlier one; null when previewing */
    private void verify(Coupon coupon, UUID customerId, BigDecimal subtotal, UUID placingOrderId) {
        Instant now = clock.instant();
        if (!coupon.isUsableAt(now)) {
            throw new BusinessException(OrderErrorCode.COUPON_NOT_ACTIVE);
        }
        if (coupon.isEveryItem()) {
            return;
        }
        if (subtotal.compareTo(coupon.getMinOrderValue()) < 0) {
            throw new BusinessException(OrderErrorCode.COUPON_MINIMUM_NOT_MET);
        }
        if (coupon.isExhausted()) {
            throw new BusinessException(OrderErrorCode.COUPON_USAGE_LIMIT_REACHED);
        }
        long used = jdbc.sql("select count(*) from coupon_redemptions where coupon_id = :coupon and customer_id = :customer")
                .param("coupon", coupon.getId()).param("customer", customerId).query(Long.class).single();
        if (used >= coupon.getPerCustomerLimit()) {
            throw new BusinessException(OrderErrorCode.COUPON_ALREADY_USED);
        }
        if (coupon.isFirstOrderOnly() && jdbc.sql("""
                        select exists (select 1 from customer_orders where customer_id = :customer and status <> 'CANCELLED'
                                       and (cast(:placing as uuid) is null or id <> :placing))""")
                .param("customer", customerId).param("placing", placingOrderId).query(Boolean.class).single()) {
            throw new BusinessException(OrderErrorCode.COUPON_FIRST_ORDER_ONLY);
        }
    }

    private static void validateTerms(Coupon.Terms t) {
        if (t.everyItem() && (t.maxDiscount() != null || t.usageLimit() != null || t.firstOrderOnly()
                || (t.minOrderValue() != null && t.minOrderValue().signum() > 0))) {
            throw BusinessException.invalidField("everyItem", "Unlimited", "a festival discount has no minimum, cap or usage limit");
        }
        if (!t.everyItem() && !t.categoryPaths().isEmpty()) {
            throw BusinessException.invalidField("categoryPaths", "SaleOnly", "only a festival discount can be limited to categories");
        }
        if (!t.endsAt().isAfter(t.startsAt())) {
            throw BusinessException.invalidField("endsAt", "After", "must be after startsAt");
        }
        if (t.discountType() == DiscountType.PERCENT && t.discountValue().compareTo(BigDecimal.valueOf(10_000)) > 0) {
            throw BusinessException.invalidField("discountValue", "Max", "must be at most 10000 basis points (100%)");
        }
        if (t.discountType() == DiscountType.FIXED && t.discountValue().stripTrailingZeros().scale() > 0) {
            throw BusinessException.invalidField("discountValue", "WholeRupees", "must be a whole number of rupees");
        }
    }

    /** @param automatic applied without the customer typing a code */
    public record Applied(UUID couponId, String code, BigDecimal discount, boolean automatic) {
    }
}
