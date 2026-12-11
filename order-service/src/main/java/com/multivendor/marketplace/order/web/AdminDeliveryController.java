package com.multivendor.marketplace.order.web;

import com.multivendor.marketplace.order.delivery.DeliverySettings;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;

/**
 * How this marketplace charges delivery. FLAT: the plan's flat charge once per order. DISTANCE: each store part by the
 * road distance from the store's pickup point to the customer's pin, in bands. ADMIN only.
 */
@RestController
@RequestMapping("/api/v1/admin/delivery-settings")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminDeliveryController {

    private final DeliverySettings settings;

    /** The current settings and bands. ADMIN only. */
    @GetMapping
    public ApiResponse<DeliverySettings.Settings> get() {
        return ApiResponse.ok(settings.current(), "Delivery settings loaded.");
    }

    /** Replace the settings and all bands. Orders already placed keep their delivery charge. ADMIN only. */
    @PutMapping
    public ApiResponse<DeliverySettings.Settings> save(@Valid @RequestBody SettingsRequest body) {
        return ApiResponse.ok(settings.save(body.mode(), body.roadFactor(), body.freeOver(),
                body.bands().stream().map(b -> new DeliverySettings.Band(b.upToKm(), b.charge())).toList(),
                CurrentUser.require().id().toString()), "Delivery settings saved.");
    }

    /**
     * @param roadFactor straight-line distance × this ≈ road distance (1.00–3.00; 1.30 suits most cities)
     * @param freeOver   a store part whose goods reach this is delivered free; null: never
     */
    public record SettingsRequest(@NotNull DeliverySettings.Mode mode,
                                  @NotNull @DecimalMin("1.00") @DecimalMax("3.00") @Digits(integer = 1, fraction = 2) BigDecimal roadFactor,
                                  @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal freeOver,
                                  @NotNull @Size(max = DeliverySettings.MAX_BANDS) List<@Valid @NotNull BandRequest> bands) {
    }

    /** Up to upToKm of road costs charge. */
    public record BandRequest(@NotNull @DecimalMin("0.1") @DecimalMax("200") @Digits(integer = 3, fraction = 1) BigDecimal upToKm,
                              @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal charge) {
    }
}
