package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.campaign.Campaigns;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Campaigns: offers and announcements administrators send; the storefront shows customers' live offers. */
@Validated
@RestController
public class CampaignController {

    private static final String TEXT = "^[^<>]*$";

    private final Campaigns campaigns;
    private final Clock clock;

    public CampaignController(Campaigns campaigns, Clock clock) {
        this.campaigns = campaigns;
        this.clock = clock;
    }

    /**
     * link: a path in the web app (/products?category=phones); imageUrl: an https image; couponCode: shown with the
     * offer (create the coupon itself under Coupons); startsAt: empty for now; at most 90 days long.
     */
    public record CampaignRequest(@NotBlank @Size(max = 120) @Pattern(regexp = TEXT) String title,
                                  @NotBlank @Size(max = 500) @Pattern(regexp = TEXT) String body,
                                  @Size(max = 300) @Pattern(regexp = "^/[^/<>\\s][^<>\\s]*$") String link,
                                  @Size(max = 500) @Pattern(regexp = "^https://[^<>\\s]+$") String imageUrl,
                                  @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]*$") String couponCode,
                                  @NotBlank @Pattern(regexp = "^(CUSTOMERS|STORES|EVERYONE)$") String audience,
                                  Boolean showOnStorefront, Instant startsAt, @NotNull Instant endsAt) {
    }

    public record CampaignResponse(UUID id, String title, String body, String link, String imageUrl, String couponCode, String audience,
                                   boolean showOnStorefront, Instant startsAt, Instant endsAt, Instant endedAt, String status,
                                   String createdBy, Instant createdAt, long reached, long opened) {
    }

    public record CampaignPage(List<CampaignResponse> content, int page, boolean more) {
    }

    /** Sends an offer or announcement. Administrators. */
    @PostMapping("/api/v1/admin/campaigns")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ResponseEntity<ApiResponse<Map<String, UUID>>> create(@Valid @RequestBody CampaignRequest b) {
        UUID id = campaigns.create(new Campaigns.Draft(b.title().strip(), b.body().strip(), blank(b.link()), blank(b.imageUrl()),
                blank(b.couponCode()) == null ? null : b.couponCode().strip().toUpperCase(), b.audience(), Boolean.TRUE.equals(b.showOnStorefront()),
                b.startsAt(), b.endsAt()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(Map.of("id", id), "Campaign created."));
    }

    /** Campaigns, newest first, with how many people each reached and opened. Administrators. */
    @GetMapping("/api/v1/admin/campaigns")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(readOnly = true)
    public ApiResponse<CampaignPage> list(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page) {
        Instant now = clock.instant();
        var rows = campaigns.list(page, 20);
        boolean more = rows.size() > 20;
        return ApiResponse.ok(new CampaignPage(rows.stream().limit(20).map(r -> new CampaignResponse(r.id(), r.title(), r.body(), r.link(),
                r.imageUrl(), r.couponCode(), r.audience(), r.showOnStorefront(), r.startsAt(), r.endsAt(), r.endedAt(), r.status(now),
                r.createdBy(), r.createdAt(), r.reached(), r.opened())).toList(), page, more), "Campaigns listed.");
    }

    /** Ends a campaign now. Administrators. */
    @PostMapping("/api/v1/admin/campaigns/{id}/end")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ApiResponse<Void> end(@PathVariable UUID id) {
        campaigns.end(id);
        return ApiResponse.ok(null, "Campaign ended.");
    }

    /** Live offers for the storefront's banner. No sign-in. */
    @GetMapping("/api/v1/campaigns/offers")
    @SecurityRequirements
    @Transactional(readOnly = true)
    public ApiResponse<List<Campaigns.Offer>> offers() {
        return ApiResponse.ok(campaigns.storefrontOffers(), "Offers listed.");
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
