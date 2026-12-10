package com.multivendor.marketplace.order;

import com.multivendor.marketplace.order.orders.NepalFiscalYear;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class NepalFiscalYearTest {

    @Test
    void theFiscalYearTurnsOnShrawanFirst() {
        // Shrawan 1, 2083 was 17 July 2026.
        assertThat(NepalFiscalYear.label(LocalDate.of(2026, 7, 16))).isEqualTo("2082/83");
        assertThat(NepalFiscalYear.label(LocalDate.of(2026, 7, 17))).isEqualTo("2083/84");
        assertThat(NepalFiscalYear.label(LocalDate.of(2026, 12, 10))).isEqualTo("2083/84");
        // Shrawan 1, 2085 is 16 July 2028.
        assertThat(NepalFiscalYear.label(LocalDate.of(2028, 7, 15))).isEqualTo("2084/85");
        assertThat(NepalFiscalYear.label(LocalDate.of(2028, 7, 16))).isEqualTo("2085/86");
        assertThat(NepalFiscalYear.label(LocalDate.of(2099, 7, 17))).isEqualTo("2156/57");
        assertThat(NepalFiscalYear.label(LocalDate.of(2099, 1, 1))).isEqualTo("2155/56");
        assertThat(NepalFiscalYear.label(LocalDate.of(2010, 1, 1))).isEqualTo("2066/67");
    }
}
