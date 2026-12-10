package com.multivendor.marketplace.shared.kernel.tenant;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SettingTest {

    @Test
    void valuesAreStoredInOneCanonicalForm() {
        assertThat(Setting.ORDER_PAYMENT_WINDOW.normalize(" pt120m ")).isEqualTo("PT2H");
        assertThat(Setting.ORDER_PAYMENT_WINDOW.normalize("P2D")).isEqualTo("PT48H");
        assertThat(Setting.ORDER_DELIVERY_CHARGE.normalize("250")).isEqualTo("250.00");
        assertThat(Setting.TIME_ZONE.normalize("Asia/Kathmandu")).isEqualTo("Asia/Kathmandu");
        assertThat(Setting.ORDER_RESERVATION_GRACE.normalize("PT0S")).isEqualTo("PT0S");
    }

    @Test
    void valuesOutsideTheirTypeOrBoundsAreRefusedWithAReadableReason() {
        assertThatThrownBy(() -> Setting.ORDER_PAYMENT_WINDOW.normalize("PT5M")).hasMessage("must be between PT15M and P6D");
        assertThatThrownBy(() -> Setting.ORDER_PAYMENT_WINDOW.normalize("P7D")).hasMessage("must be between PT15M and P6D");
        assertThatThrownBy(() -> Setting.ORDER_PAYMENT_WINDOW.normalize("-PT1H")).hasMessage("must be between PT15M and P6D");
        assertThatThrownBy(() -> Setting.ORDER_PAYMENT_WINDOW.normalize("24 hours")).hasMessageContaining("ISO-8601");
        assertThatThrownBy(() -> Setting.ORDER_DELIVERY_CHARGE.normalize("-1")).hasMessageContaining("between 0 and 100000");
        assertThatThrownBy(() -> Setting.ORDER_DELIVERY_CHARGE.normalize("10.005")).hasMessageContaining("2 decimals");
        assertThatThrownBy(() -> Setting.ORDER_DELIVERY_CHARGE.normalize("1e3")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Setting.TIME_ZONE.normalize("Mars/Olympus")).hasMessageContaining("time zone");
        assertThatThrownBy(() -> Setting.TIME_ZONE.normalize(" ")).hasMessage("must not be empty");
    }

    @Test
    void everyDefaultIsValidAndAMissingValueMeansTheDefault() {
        for (Setting s : Setting.values()) {
            assertThat(s.normalize(s.defaultValue())).as(s.name()).isNotBlank();
        }
        Entitlements e = new Entitlements(UUID.randomUUID(), "shop", "Shop", TenantStatus.ACTIVE, 1, Set.of(), Map.of(),
                Map.of(Setting.ORDER_PAYMENT_WINDOW, "PT2H"));
        assertThat(e.duration(Setting.ORDER_PAYMENT_WINDOW)).isEqualTo(Duration.ofHours(2));
        assertThat(e.duration(Setting.ORDER_ACCEPTANCE_WINDOW)).isEqualTo(Duration.ofHours(24));
        assertThat(e.money(Setting.ORDER_DELIVERY_CHARGE)).isEqualByComparingTo("500");
        assertThat(e.zone().getId()).isEqualTo("Asia/Kathmandu");
        assertThat(new Entitlements(null, "x", "x", TenantStatus.ACTIVE, 1, Set.of(), Map.of(), null).settings()).isEmpty();
    }
}
