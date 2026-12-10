package com.multivendor.marketplace.order.orders;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Spreads an order discount over its lines in proportion to line value (guide 6.5), so that a later partial
 * cancellation or return gives back exactly that line's share.
 *
 * <p>Rounding rule: shares are computed in paisa; each line first gets its exact share rounded down, and the
 * paisa left over go one at a time to the lines with the largest remainders (ties: the larger line first). The
 * shares always add up to the discount exactly, and no share can exceed its line's value.
 */
public final class DiscountSplit {

    private DiscountSplit() {
    }

    public static List<BigDecimal> split(BigDecimal discount, List<BigDecimal> lineTotals) {
        if (lineTotals.isEmpty()) {
            throw new IllegalArgumentException("no lines");
        }
        long total = paisa(lineTotals.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        long toSpread = paisa(discount);
        if (toSpread < 0 || toSpread > total) {
            throw new IllegalArgumentException("discount must be between 0 and the subtotal");
        }
        int n = lineTotals.size();
        long[] shares = new long[n];
        long[] remainders = new long[n];
        long assigned = 0;
        for (int i = 0; i < n; i++) {
            long line = paisa(lineTotals.get(i));
            // exact share = toSpread * line / total; keep the integer part and the remainder.
            BigDecimal[] division = BigDecimal.valueOf(toSpread).multiply(BigDecimal.valueOf(line))
                    .divideAndRemainder(BigDecimal.valueOf(total));
            shares[i] = division[0].longValueExact();
            remainders[i] = division[1].longValueExact();
            assigned += shares[i];
        }
        List<Integer> order = new ArrayList<>(IntStream.range(0, n).boxed().toList());
        order.sort(Comparator.<Integer>comparingLong(i -> remainders[i]).reversed()
                .thenComparing(Comparator.<Integer>comparingLong(i -> paisa(lineTotals.get(i))).reversed())
                .thenComparingInt(i -> i));
        for (int k = 0; k < toSpread - assigned; k++) {
            shares[order.get(k)]++;
        }
        List<BigDecimal> result = new ArrayList<>(n);
        for (long share : shares) {
            result.add(BigDecimal.valueOf(share, 2));
        }
        return result;
    }

    private static long paisa(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY).unscaledValue().longValueExact();
    }
}
