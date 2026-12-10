package com.multivendor.marketplace.order;

import com.multivendor.marketplace.order.orders.CustomerOrderStatus;
import com.multivendor.marketplace.order.orders.DiscountSplit;
import com.multivendor.marketplace.order.orders.PaymentStatus;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.multivendor.marketplace.order.orders.VendorOrderStatus.ACCEPTED;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.AWAITING_ACCEPTANCE;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.CANCELLED;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.DELIVERED;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.DELIVERY_FAILED;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.DISPATCHED;
import static com.multivendor.marketplace.order.orders.VendorOrderStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The money and status rules of guide 6.5, 7.3 and 9.5, without a database. */
class OrderRulesTest {

    @Test
    void couponIsSpreadInProportionToItemValueAsInTheGuide() {
        assertThat(DiscountSplit.split(rs("450"), List.of(rs("4000"), rs("3000"), rs("2000"))))
                .containsExactly(rs("200.00"), rs("150.00"), rs("100.00"));
    }

    @Test
    void unevenSplitsAddUpExactlyAndGoToTheLargestRemainders() {
        // 100 over three equal lines: 33.33 each, the last paisa to the first line on equal remainders.
        assertThat(DiscountSplit.split(rs("100"), List.of(rs("100"), rs("100"), rs("100"))))
                .containsExactly(rs("33.34"), rs("33.33"), rs("33.33"));
        // A discount equal to the whole subtotal takes each line to zero, never below.
        assertThat(DiscountSplit.split(rs("999"), List.of(rs("499.50"), rs("499.50")))).containsExactly(rs("499.50"), rs("499.50"));
        assertThatThrownBy(() -> DiscountSplit.split(rs("1000"), List.of(rs("999")))).isInstanceOf(IllegalArgumentException.class);
    }

    @RepeatedTest(200)
    void sharesAlwaysSumToTheDiscountAndNeverExceedALine() {
        Random random = new Random();
        int n = 1 + random.nextInt(8);
        List<BigDecimal> lines = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            lines.add(BigDecimal.valueOf(100 + random.nextInt(10_000_000), 2));
        }
        BigDecimal subtotal = lines.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discount = subtotal.multiply(BigDecimal.valueOf(random.nextDouble())).setScale(0, java.math.RoundingMode.DOWN).setScale(2);
        List<BigDecimal> shares = DiscountSplit.split(discount, lines);
        assertThat(shares.stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(discount);
        for (int i = 0; i < n; i++) {
            assertThat(shares.get(i)).isBetween(BigDecimal.ZERO, lines.get(i));
        }
    }

    @Test
    void customerSeesOneStatusBuiltFromTheVendorParts() {
        assertThat(CustomerOrderStatus.of(List.of(AWAITING_ACCEPTANCE, AWAITING_ACCEPTANCE))).isEqualTo(CustomerOrderStatus.PLACED);
        assertThat(CustomerOrderStatus.of(List.of(ACCEPTED, AWAITING_ACCEPTANCE))).isEqualTo(CustomerOrderStatus.PLACED);
        assertThat(CustomerOrderStatus.of(List.of(ACCEPTED, ACCEPTED))).isEqualTo(CustomerOrderStatus.CONFIRMED);
        assertThat(CustomerOrderStatus.of(List.of(DISPATCHED, ACCEPTED))).isEqualTo(CustomerOrderStatus.PARTIALLY_DISPATCHED);
        assertThat(CustomerOrderStatus.of(List.of(DISPATCHED, DELIVERY_FAILED))).isEqualTo(CustomerOrderStatus.DISPATCHED);
        assertThat(CustomerOrderStatus.of(List.of(DELIVERED, DISPATCHED, DISPATCHED))).isEqualTo(CustomerOrderStatus.PARTIALLY_DELIVERED);
        assertThat(CustomerOrderStatus.of(List.of(DELIVERED, DELIVERED))).isEqualTo(CustomerOrderStatus.DELIVERED);
        assertThat(CustomerOrderStatus.of(List.of(REJECTED, ACCEPTED))).isEqualTo(CustomerOrderStatus.PARTIALLY_CANCELLED);
        assertThat(CustomerOrderStatus.of(List.of(CANCELLED, DELIVERED))).isEqualTo(CustomerOrderStatus.DELIVERED);
        assertThat(CustomerOrderStatus.of(List.of(CANCELLED, REJECTED))).isEqualTo(CustomerOrderStatus.CANCELLED);
    }

    @Test
    void onlyVerifiedMoneyCountsTowardsPaymentStatus() {
        assertThat(PaymentStatus.of(rs("9050"), rs("0"), rs("0"))).isEqualTo(PaymentStatus.UNPAID);
        assertThat(PaymentStatus.of(rs("9050"), rs("5000"), rs("0"))).isEqualTo(PaymentStatus.PARTIALLY_PAID);
        assertThat(PaymentStatus.of(rs("9050"), rs("9050"), rs("0"))).isEqualTo(PaymentStatus.PAID);
        assertThat(PaymentStatus.of(rs("7150"), rs("9050"), rs("0"))).isEqualTo(PaymentStatus.OVERPAID);
        assertThat(PaymentStatus.of(rs("7150"), rs("9050"), rs("1900"))).isEqualTo(PaymentStatus.PARTIALLY_REFUNDED);
        assertThat(PaymentStatus.of(rs("0"), rs("5000"), rs("5000"))).isEqualTo(PaymentStatus.REFUNDED);
    }

    private static BigDecimal rs(String amount) {
        return new BigDecimal(amount);
    }
}
