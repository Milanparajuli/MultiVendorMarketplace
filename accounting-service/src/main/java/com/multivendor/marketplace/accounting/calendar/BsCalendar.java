package com.multivendor.marketplace.accounting.calendar;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Bikram Sambat dates, the calendar of Nepal's fiscal year and its tax documents.
 *
 * <p>BS month lengths are fixed by the calendar committee each year, not by a formula, so they are data. The
 * table runs from BS 2070 to 2088 (sharingapples/nepali-date, checked against the new years 2080-2083 and the
 * fiscal years 2081/82 and 2082/83); dates outside it are refused rather than guessed. Extend {@link #MONTHS} when
 * a new year's calendar is published.
 *
 * <p>The fiscal year starts on Shrawan 1 (month 4) and ends on the last day of Ashadh (month 3) of the next BS year.
 */
public final class BsCalendar {

    /** Nepal's time zone: a payment at 23:00 UTC belongs to the next Nepali day. */
    public static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

    static final int FIRST_YEAR = 2070;
    /** BS 2070 Baisakh 1. */
    static final LocalDate EPOCH = LocalDate.of(2013, 4, 14);

    /** Baisakh .. Chaitra, per year from {@link #FIRST_YEAR}. */
    static final int[][] MONTHS = {
            {31, 31, 31, 32, 31, 31, 29, 30, 30, 29, 30, 30}, // 2070
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2071
            {31, 32, 31, 32, 31, 30, 30, 29, 30, 29, 30, 30}, // 2072
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 31}, // 2073
            {31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30}, // 2074
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2075
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30}, // 2076
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31}, // 2077
            {31, 31, 31, 32, 31, 31, 30, 29, 30, 29, 30, 30}, // 2078
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2079
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 29, 30, 30}, // 2080
            {31, 32, 31, 32, 31, 30, 30, 30, 29, 30, 29, 31}, // 2081
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2082
            {31, 31, 32, 31, 31, 31, 30, 29, 30, 29, 30, 30}, // 2083
            {31, 31, 32, 31, 31, 30, 30, 30, 29, 30, 30, 30}, // 2084
            {31, 32, 31, 32, 30, 31, 30, 30, 29, 30, 30, 30}, // 2085
            {30, 32, 31, 32, 31, 30, 30, 30, 29, 30, 30, 30}, // 2086
            {31, 31, 32, 31, 31, 31, 30, 30, 29, 30, 30, 30}, // 2087
            {30, 31, 32, 32, 30, 31, 30, 30, 29, 30, 30, 30}, // 2088
    };

    static final String[] MONTH_NAMES = {"Baisakh", "Jestha", "Ashadh", "Shrawan", "Bhadra", "Ashwin", "Kartik", "Mangsir",
            "Poush", "Magh", "Falgun", "Chaitra"};

    private BsCalendar() {
    }

    /** A Bikram Sambat date; month 1 is Baisakh. */
    public record BsDate(int year, int month, int day) {

        /** e.g. 2082-04-01 */
        @Override
        public String toString() {
            return "%04d-%02d-%02d".formatted(year, month, day);
        }

        public String monthName() {
            return MONTH_NAMES[month - 1];
        }

        /** The fiscal year this date belongs to, by its starting BS year: Shrawan 2082 to Ashadh 2083 is 2082. */
        public int fiscalYear() {
            return month >= 4 ? year : year - 1;
        }
    }

    public static LocalDate nepalDate(Instant instant) {
        return instant.atZone(NEPAL).toLocalDate();
    }

    public static BsDate toBs(LocalDate date) {
        long days = ChronoUnit.DAYS.between(EPOCH, date);
        if (days < 0) {
            throw outOfRange();
        }
        for (int y = 0; y < MONTHS.length; y++) {
            for (int m = 0; m < 12; m++) {
                if (days < MONTHS[y][m]) {
                    return new BsDate(FIRST_YEAR + y, m + 1, (int) days + 1);
                }
                days -= MONTHS[y][m];
            }
        }
        throw outOfRange();
    }

    public static LocalDate toAd(BsDate date) {
        int y = date.year() - FIRST_YEAR;
        if (y < 0 || y >= MONTHS.length || date.month() < 1 || date.month() > 12 || date.day() < 1
                || date.day() > MONTHS[y][date.month() - 1]) {
            throw outOfRange();
        }
        long days = date.day() - 1;
        for (int i = 0; i < y; i++) {
            for (int len : MONTHS[i]) {
                days += len;
            }
        }
        for (int m = 0; m < date.month() - 1; m++) {
            days += MONTHS[y][m];
        }
        return EPOCH.plusDays(days);
    }

    public static int monthLength(int bsYear, int bsMonth) {
        int y = bsYear - FIRST_YEAR;
        if (y < 0 || y >= MONTHS.length) {
            throw outOfRange();
        }
        return MONTHS[y][bsMonth - 1];
    }

    /** e.g. 2082 → "2082/83" */
    public static String fiscalLabel(int fiscalYear) {
        return fiscalYear + "/" + "%02d".formatted((fiscalYear + 1) % 100);
    }

    /**
     * The 12 months of a fiscal year in order (Shrawan of {@code fiscalYear} to Ashadh of the next year).
     *
     * @return per period: {bsYear, bsMonth}
     */
    public static int[][] fiscalMonths(int fiscalYear) {
        int[][] months = new int[12][];
        for (int i = 0; i < 12; i++) {
            int month = (3 + i) % 12 + 1;
            months[i] = new int[]{month >= 4 ? fiscalYear : fiscalYear + 1, month};
        }
        return months;
    }

    private static BusinessException outOfRange() {
        return new BusinessException(AccountingErrorCode.DATE_OUTSIDE_CALENDAR);
    }
}
