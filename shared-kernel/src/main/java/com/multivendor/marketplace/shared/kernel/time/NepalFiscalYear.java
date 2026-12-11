package com.multivendor.marketplace.shared.kernel.time;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Nepal's fiscal year (Shrawan 1 to the end of Ashadh, Bikram Sambat) for a date, labelled as IRD writes it, e.g.
 * "2083/84". The start dates are those of accounting-service's BS calendar, which covers 2070 to 2088; after that
 * the year is taken to start on 17 July (Shrawan 1 falls on 16 or 17 July) until the table is extended.
 */
public final class NepalFiscalYear {

    public static final ZoneId NEPAL = ZoneId.of("Asia/Kathmandu");

    /** Shrawan 1 of BS years 2070..2088, in AD. */
    private static final LocalDate[] SHRAWAN_1 = {
            LocalDate.of(2013, 7, 16), LocalDate.of(2014, 7, 17), LocalDate.of(2015, 7, 17), LocalDate.of(2016, 7, 16),
            LocalDate.of(2017, 7, 16), LocalDate.of(2018, 7, 17), LocalDate.of(2019, 7, 17), LocalDate.of(2020, 7, 16),
            LocalDate.of(2021, 7, 16), LocalDate.of(2022, 7, 17), LocalDate.of(2023, 7, 17), LocalDate.of(2024, 7, 16),
            LocalDate.of(2025, 7, 17), LocalDate.of(2026, 7, 17), LocalDate.of(2027, 7, 17), LocalDate.of(2028, 7, 16),
            LocalDate.of(2029, 7, 16), LocalDate.of(2030, 7, 17), LocalDate.of(2031, 7, 17)};
    private static final int FIRST_BS_YEAR = 2070;

    private NepalFiscalYear() {
    }

    /** The BS year the fiscal year containing {@code date} starts in (2083 for 2083/84). */
    public static int startYear(LocalDate date) {
        LocalDate last = SHRAWAN_1[SHRAWAN_1.length - 1];
        if (!date.isBefore(last)) {
            int bsYear = FIRST_BS_YEAR + SHRAWAN_1.length - 1 + (date.getYear() - last.getYear());
            return date.isBefore(LocalDate.of(date.getYear(), 7, 17)) ? bsYear - 1 : bsYear;
        }
        for (int i = SHRAWAN_1.length - 1; i >= 0; i--) {
            if (!date.isBefore(SHRAWAN_1[i])) {
                return FIRST_BS_YEAR + i;
            }
        }
        // Before 2070: about 56 years and 8.5 months ahead of AD.
        return date.isBefore(LocalDate.of(date.getYear(), 7, 16)) ? date.getYear() + 56 : date.getYear() + 57;
    }

    /** e.g. "2083-84": the fiscal year as reference numbers start. */
    public static String code(LocalDate date) {
        int start = startYear(date);
        return start + "-" + "%02d".formatted((start + 1) % 100);
    }

    /** e.g. "2083/84". */
    public static String label(LocalDate date) {
        int start = startYear(date);
        return start + "/" + "%02d".formatted((start + 1) % 100);
    }
}
