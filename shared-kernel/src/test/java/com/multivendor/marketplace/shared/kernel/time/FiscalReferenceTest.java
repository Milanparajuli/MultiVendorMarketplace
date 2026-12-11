package com.multivendor.marketplace.shared.kernel.time;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FiscalReferenceTest {

    @Test
    void referencesStartWithTheFiscalYearAndNeverRepeatWhatIsTaken() {
        Clock beforeShrawan = Clock.fixed(Instant.parse("2027-07-10T06:00:00Z"), ZoneOffset.UTC);
        Clock afterShrawan = Clock.fixed(Instant.parse("2027-07-20T06:00:00Z"), ZoneOffset.UTC);
        assertThat(FiscalReference.next(beforeShrawan, r -> false)).startsWith("2083-84-").matches(FiscalReference.FORMAT);
        assertThat(FiscalReference.next(afterShrawan, r -> false)).startsWith("2084-85-");

        Set<String> issued = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            assertThat(issued.add(FiscalReference.next(afterShrawan, issued::contains))).isTrue();
        }
        assertThat(String.join("", issued)).doesNotContain("O").doesNotContain("I").doesNotContain("L");
        assertThatThrownBy(() -> FiscalReference.next(afterShrawan, r -> true)).isInstanceOf(IllegalStateException.class);
    }
}
