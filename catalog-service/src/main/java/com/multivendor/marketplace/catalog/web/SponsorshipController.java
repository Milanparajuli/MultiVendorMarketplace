package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.sponsor.Sponsorships;
import com.multivendor.marketplace.catalog.sponsor.Sponsorships.Settings;
import com.multivendor.marketplace.catalog.sponsor.Sponsorships.SponsoredCard;
import com.multivendor.marketplace.catalog.sponsor.Sponsorships.Sponsorship;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Sponsored products: shown in labelled slots; stores request them, staff approve, the fee goes to the settlement. */
@Validated
@RestController
@RequiredArgsConstructor
@RequiresFeature(Feature.SPONSORED_PRODUCTS)
public class SponsorshipController {

    static final String STATUS = "^(REQUESTED|LIVE|ENDED|REJECTED|CANCELLED)$";

    private final Sponsorships sponsorships;
    private final VendorAccess access;

    public record SponsorRequest(@NotNull UUID productId, @Min(1) @Max(30) int days) {
    }

    public record DecisionRequest(@Size(max = 300) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String reason) {
    }

    public record RejectRequest(@NotBlank @Size(max = 300) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String reason) {
    }

    public record SettingsRequest(@NotNull Boolean enabled,
                                  @NotNull @DecimalMin("0.00") @DecimalMax("1000000.00") @Digits(integer = 10, fraction = 2) BigDecimal dailyRate,
                                  @Min(0) @Max(5000) int vatRateBps, @Min(1) @Max(12) int maxSlots) {
    }

    /** Running sponsored products for a page (rotating); in a category when given. Each counts an impression. Public. */
    @GetMapping("/api/v1/catalog/sponsored")
    @SecurityRequirements
    public ApiResponse<List<SponsoredCard>> slots(@RequestParam(required = false) UUID categoryId,
                                                  @RequestParam(defaultValue = "4") @Min(1) @Max(12) int size) {
        return ApiResponse.ok(sponsorships.slots(categoryId, size), "Sponsored products loaded.");
    }

    /** A shopper opened a sponsored product. Public. */
    @PostMapping("/api/v1/catalog/sponsored/{sponsorshipId}/click")
    @SecurityRequirements
    public ApiResponse<Void> click(@PathVariable UUID sponsorshipId) {
        sponsorships.click(sponsorshipId);
        return ApiResponse.ok("Click recorded.");
    }

    /** The price list a store sees before asking. Needs VIEW_PRODUCTS. */
    @GetMapping("/api/v1/catalog/vendors/{vendorId}/sponsorships/settings")
    public ApiResponse<Settings> vendorSettings(@PathVariable UUID vendorId) {
        access.require(vendorId, ProductService.VIEW);
        return ApiResponse.ok(sponsorships.settings(), "Sponsorship prices loaded.");
    }

    @GetMapping("/api/v1/catalog/vendors/{vendorId}/sponsorships")
    public ApiResponse<CursorPage<Sponsorship>> vendorList(@PathVariable UUID vendorId,
                                                           @RequestParam(required = false) @Pattern(regexp = STATUS) String status,
                                                           @RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        access.require(vendorId, ProductService.VIEW);
        return ApiResponse.ok(sponsorships.list(vendorId, status, page, size), "Sponsorships loaded.");
    }

    /** Ask to sponsor a live product for 1-30 days at today's rate. Needs MANAGE_PRODUCTS. */
    @PostMapping("/api/v1/catalog/vendors/{vendorId}/sponsorships")
    public ApiResponse<Sponsorship> request(@PathVariable UUID vendorId, @Valid @RequestBody SponsorRequest body) {
        UUID actor = access.requireActive(vendorId, ProductService.PERMISSION);
        return ApiResponse.ok(sponsorships.request(vendorId, body.productId(), body.days(), actor.toString()), "Sponsorship requested.");
    }

    @PostMapping("/api/v1/catalog/vendors/{vendorId}/sponsorships/{sponsorshipId}/cancel")
    public ApiResponse<Sponsorship> cancel(@PathVariable UUID vendorId, @PathVariable UUID sponsorshipId) {
        access.require(vendorId, ProductService.PERMISSION);
        return ApiResponse.ok(sponsorships.cancel(vendorId, sponsorshipId), "Request withdrawn.");
    }

    @GetMapping("/api/v1/admin/catalog/sponsorships")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN', 'FINANCE')")
    public ApiResponse<CursorPage<Sponsorship>> all(@RequestParam(required = false) @Pattern(regexp = STATUS) String status,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(sponsorships.list(null, status, page, size), "Sponsorships loaded.");
    }

    /** Approve: runs from now for the days asked; the fee and VAT go to the store's next settlement. */
    @PostMapping("/api/v1/admin/catalog/sponsorships/{sponsorshipId}/approve")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<Sponsorship> approve(@PathVariable UUID sponsorshipId, @Valid @RequestBody(required = false) DecisionRequest body) {
        String reason = body == null || body.reason() == null || body.reason().isBlank() ? null : body.reason().strip();
        return ApiResponse.ok(sponsorships.decide(sponsorshipId, true, reason, CurrentUser.require().id().toString()), "Sponsorship approved.");
    }

    @PostMapping("/api/v1/admin/catalog/sponsorships/{sponsorshipId}/reject")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<Sponsorship> reject(@PathVariable UUID sponsorshipId, @Valid @RequestBody RejectRequest body) {
        return ApiResponse.ok(sponsorships.decide(sponsorshipId, false, body.reason().strip(), CurrentUser.require().id().toString()),
                "Sponsorship rejected.");
    }

    @GetMapping("/api/v1/admin/catalog/sponsorships/settings")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN', 'FINANCE')")
    public ApiResponse<Settings> settings() {
        return ApiResponse.ok(sponsorships.settings(), "Sponsorship settings loaded.");
    }

    /** The daily rate, VAT and slots per page. Requests already made keep their price. */
    @PutMapping("/api/v1/admin/catalog/sponsorships/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Settings> updateSettings(@Valid @RequestBody SettingsRequest body) {
        return ApiResponse.ok(sponsorships.updateSettings(body.enabled(), body.dailyRate(), body.vatRateBps(), body.maxSlots(),
                CurrentUser.require().id().toString()), "Sponsorship settings saved.");
    }
}
