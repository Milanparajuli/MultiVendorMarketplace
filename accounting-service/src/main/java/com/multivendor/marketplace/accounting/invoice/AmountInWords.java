package com.multivendor.marketplace.accounting.invoice;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Rupees in words in the Nepali system (thousand, lakh, crore), as printed on tax invoices. */
public final class AmountInWords {

    private static final String[] ONES = {"", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven",
            "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
    private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

    private AmountInWords() {
    }

    /** 123456.50 → "Rupees One Lakh Twenty Three Thousand Four Hundred Fifty Six and Fifty Paisa Only" */
    public static String of(BigDecimal amount) {
        BigDecimal a = amount.abs().setScale(2, RoundingMode.HALF_UP);
        long rupees = a.longValue();
        int paisa = a.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        StringBuilder out = new StringBuilder("Rupees ").append(rupees == 0 ? "Zero" : words(rupees));
        if (paisa > 0) {
            out.append(" and ").append(below100(paisa)).append(" Paisa");
        }
        return out.append(" Only").toString();
    }

    private static String words(long n) {
        StringBuilder s = new StringBuilder();
        long crore = n / 10_000_000;
        n %= 10_000_000;
        if (crore > 0) {
            s.append(words(crore)).append(" Crore ");
        }
        append(s, n / 100_000, "Lakh");
        n %= 100_000;
        append(s, n / 1000, "Thousand");
        n %= 1000;
        append(s, n / 100, "Hundred");
        n %= 100;
        if (n > 0) {
            s.append(below100((int) n));
        }
        return s.toString().strip();
    }

    private static void append(StringBuilder s, long n, String unit) {
        if (n > 0) {
            s.append(below100((int) n)).append(' ').append(unit).append(' ');
        }
    }

    private static String below100(int n) {
        return n < 20 ? ONES[n] : (TENS[n / 10] + (n % 10 == 0 ? "" : " " + ONES[n % 10]));
    }
}
