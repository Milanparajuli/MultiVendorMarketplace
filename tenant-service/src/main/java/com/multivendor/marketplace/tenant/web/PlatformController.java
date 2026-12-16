package com.multivendor.marketplace.tenant.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.tenant.plan.PlanService;
import com.multivendor.marketplace.tenant.query.TenantQueryMapper;
import com.multivendor.marketplace.tenant.tenant.TenantAdminService;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.Catalogue;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.ChangePlanRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.CreateTenantRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.DomainRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.FeatureInfo;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.FeatureOverrideRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.LimitOverrideRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.PlanRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.PlanResponse;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.ProfileRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.QuotaInfo;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.StatusRequest;
import com.multivendor.marketplace.tenant.web.dto.TenantDtos.TenantResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;

/**
 * The platform owner's console: plans and marketplaces. SUPER_ADMIN only, signed in at the platform level
 * (not inside a marketplace).
 */
@Validated
@RestController
@RequestMapping("/api/v1/platform")
@PreAuthorize("hasRole('SUPER_ADMIN') and T(com.multivendor.marketplace.shared.kernel.tenant.TenantContext).isPlatform()")
@RequiredArgsConstructor
public class PlatformController {

    private static final Set<String> SORTS = Set.of("createdAt", "name", "slug");

    private final com.multivendor.marketplace.tenant.tenant.TenantDatabaseProvisioner databases;
    private final com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService databaseService;
    private final PlanService plans;
    private final TenantAdminService tenants;
    private final TenantQueryMapper queries;

    /** Every feature, limit and business rule a plan can contain, with what each means and the bounds of each rule. SUPER_ADMIN only. */
    @GetMapping("/catalogue")
    public ApiResponse<Catalogue> catalogue() {
        return ApiResponse.ok(new Catalogue(
                Arrays.stream(Feature.values()).map(f -> new FeatureInfo(f, f.requires(), f.description())).toList(),
                Arrays.stream(Quota.values()).map(q -> new QuotaInfo(q, q.monthly(), q.description())).toList(),
                Arrays.stream(com.multivendor.marketplace.shared.kernel.tenant.Setting.values()).map(s -> new com.multivendor.marketplace.tenant.web.dto.TenantDtos.SettingInfo(s, s.type(),
                        s.defaultValue(), s.min(), s.max(), s.description())).toList()), "Catalogue loaded.");
    }

    // ---- plans ----------------------------------------------------------------------------------------------

    /** All plans, cheapest first, with how many marketplaces use each. SUPER_ADMIN only. */
    @GetMapping("/plans")
    public ApiResponse<java.util.List<PlanResponse>> plans() {
        return ApiResponse.ok(plans.list().stream().map(PlanResponse::from).toList(), "Plans loaded.");
    }

    /** Create a plan: price, features and limits (a limit left out is unlimited). SUPER_ADMIN only. */
    @PostMapping("/plans")
    public ResponseEntity<ApiResponse<PlanResponse>> createPlan(@Valid @RequestBody PlanRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(PlanResponse.from(plans.create(body.code(), body.terms())), "Plan created."));
    }

    /**
     * Change a plan. Applies at once to every marketplace on it: features switched off disappear from their
     * services within seconds. The code cannot change. Inactive plans cannot be chosen for new marketplaces.
     * SUPER_ADMIN only.
     */
    @PutMapping("/plans/{planId}")
    public ApiResponse<PlanResponse> updatePlan(@PathVariable UUID planId, @Valid @RequestBody PlanRequest body) {
        return ApiResponse.ok(PlanResponse.from(plans.update(planId, body.terms())), "Plan updated.");
    }

    // ---- tenants --------------------------------------------------------------------------------------------

    /** Marketplaces, filtered by status, plan or text (slug, name, contact email). SUPER_ADMIN only. */
    @GetMapping("/tenants")
    public ApiResponse<PageResponse<TenantQueryMapper.TenantRow>> list(
            @RequestParam(required = false) TenantStatus status,
            @RequestParam(required = false) @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,39}$") String planCode,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "createdAt,desc") @Pattern(regexp = "^[A-Za-z]+(,(asc|desc))?$") String sort) {
        QueryPage query = QueryPage.of(Pages.request(page, size, sort, SORTS, Sort.by(Sort.Direction.DESC, "createdAt")));
        var filter = new TenantQueryMapper.Filter(status == null ? null : status.name(), planCode,
                SqlLike.contains(q));
        return ApiResponse.ok(query.toResponse(queries.search(filter, query), queries.count(filter), r -> r), "Marketplaces loaded.");
    }

    /**
     * Create a marketplace with its plan and first administrator. It starts PROVISIONING while every service
     * prepares its data, then becomes ACTIVE by itself (usually within seconds; see pendingServices).
     * SUPER_ADMIN only.
     */
    @PostMapping("/tenants")
    public ResponseEntity<ApiResponse<TenantResponse>> create(@Valid @RequestBody CreateTenantRequest body) {
        var admin = new TenantAdminService.FirstAdmin(body.admin().email(), body.admin().fullName(), body.admin().phone(), body.admin().password());
        var created = tenants.create(body.slug(), body.profile().profile(), body.planCode(), admin, body.database().username(),
                body.database().server());
        // Its own database, after the marketplace is committed (a database cannot be created inside a transaction).
        databases.provisionQuietly(created.tenant().getId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(TenantResponse.from(created), "Marketplace created."));
    }

    /**
     * A new database password for the marketplace: generated, stored sealed (ML-KEM-1024), set on its login and sent to
     * every service, which use it for new connections; open connections keep working. SUPER_ADMIN only.
     */
    @PostMapping("/tenants/{tenantId}/database/password")
    public ApiResponse<com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService.DatabaseView> rotateDatabasePassword(
            @PathVariable UUID tenantId) {
        return ApiResponse.ok(databaseService.rotate(tenantId), "Database password changed.");
    }

    /** One marketplace: plan, effective features and limits, overrides, set-up progress, domains, database. SUPER_ADMIN only. */
    @GetMapping("/tenants/{tenantId}")
    public ApiResponse<TenantResponse> get(@PathVariable UUID tenantId) {
        return ApiResponse.ok(TenantResponse.from(tenants.get(tenantId)), "Marketplace loaded.");
    }

    /** Change name and contacts. SUPER_ADMIN only. */
    @PutMapping("/tenants/{tenantId}/profile")
    public ApiResponse<TenantResponse> profile(@PathVariable UUID tenantId, @Valid @RequestBody ProfileRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.updateProfile(tenantId, body.profile())), "Marketplace updated.");
    }

    /** Move the marketplace to another plan. Takes effect at once. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/plan")
    public ApiResponse<TenantResponse> changePlan(@PathVariable UUID tenantId, @Valid @RequestBody ChangePlanRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.changePlan(tenantId, body.planCode(), body.reason().strip())), "Plan changed.");
    }

    /** Switch one feature on or off for this marketplace whatever its plan says, optionally until a date. SUPER_ADMIN only. */
    @PutMapping("/tenants/{tenantId}/features/{feature}")
    public ApiResponse<TenantResponse> overrideFeature(@PathVariable UUID tenantId, @PathVariable Feature feature,
                                                       @Valid @RequestBody FeatureOverrideRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.overrideFeature(tenantId, feature, body.enabled(), body.expiresAt(),
                body.reason().strip())), "Feature override saved.");
    }

    /** Remove a feature override: the plan decides again. SUPER_ADMIN only. */
    @DeleteMapping("/tenants/{tenantId}/features/{feature}")
    public ApiResponse<TenantResponse> clearFeature(@PathVariable UUID tenantId, @PathVariable Feature feature) {
        return ApiResponse.ok(TenantResponse.from(tenants.clearFeature(tenantId, feature)), "Feature override removed.");
    }

    /** Set a different limit for this marketplace (empty limit: unlimited), optionally until a date. SUPER_ADMIN only. */
    @PutMapping("/tenants/{tenantId}/limits/{quota}")
    public ApiResponse<TenantResponse> overrideLimit(@PathVariable UUID tenantId, @PathVariable Quota quota,
                                                     @Valid @RequestBody LimitOverrideRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.overrideLimit(tenantId, quota, body.limit(), body.expiresAt(),
                body.reason().strip())), "Limit override saved.");
    }

    /**
     * Give this marketplace its own value of a business rule (e.g. ORDER_PAYMENT_WINDOW = PT2H), optionally until
     * a date. Checked against the rule's bounds; applies from now on in every service within seconds; orders and
     * payments already decided keep their value. SUPER_ADMIN only.
     */
    @PutMapping("/tenants/{tenantId}/settings/{setting}")
    public ApiResponse<TenantResponse> overrideSetting(@PathVariable UUID tenantId, @PathVariable com.multivendor.marketplace.shared.kernel.tenant.Setting setting,
                                                       @Valid @RequestBody com.multivendor.marketplace.tenant.web.dto.TenantDtos.SettingOverrideRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.overrideSetting(tenantId, setting, body.value(), body.expiresAt(),
                body.reason().strip())), "Setting saved.");
    }

    /** Remove a setting override: the plan's value (or the default) applies again. SUPER_ADMIN only. */
    @DeleteMapping("/tenants/{tenantId}/settings/{setting}")
    public ApiResponse<TenantResponse> clearSetting(@PathVariable UUID tenantId, @PathVariable com.multivendor.marketplace.shared.kernel.tenant.Setting setting) {
        return ApiResponse.ok(TenantResponse.from(tenants.clearSetting(tenantId, setting)), "Setting override removed.");
    }

    /** Remove a limit override: the plan decides again. SUPER_ADMIN only. */
    @DeleteMapping("/tenants/{tenantId}/limits/{quota}")
    public ApiResponse<TenantResponse> clearLimit(@PathVariable UUID tenantId, @PathVariable Quota quota) {
        return ApiResponse.ok(TenantResponse.from(tenants.clearLimit(tenantId, quota)), "Limit override removed.");
    }

    /** Stop the marketplace: every request to it is refused until reinstated. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/suspend")
    public ApiResponse<TenantResponse> suspend(@PathVariable UUID tenantId, @Valid @RequestBody StatusRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.changeStatus(tenantId, TenantStatus.SUSPENDED, body.reason().strip())), "Marketplace suspended.");
    }

    /** Open a suspended or overdue marketplace again. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/reinstate")
    public ApiResponse<TenantResponse> reinstate(@PathVariable UUID tenantId, @Valid @RequestBody StatusRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.changeStatus(tenantId, TenantStatus.ACTIVE, body.reason().strip())), "Marketplace reinstated.");
    }

    /** Subscription unpaid: the marketplace can be read but nothing changed. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/overdue")
    public ApiResponse<TenantResponse> overdue(@PathVariable UUID tenantId, @Valid @RequestBody StatusRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.changeStatus(tenantId, TenantStatus.OVERDUE, body.reason().strip())), "Marketplace marked overdue.");
    }

    /** Close the marketplace for good. Cannot be undone. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/terminate")
    public ApiResponse<TenantResponse> terminate(@PathVariable UUID tenantId, @Valid @RequestBody StatusRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.changeStatus(tenantId, TenantStatus.TERMINATED, body.reason().strip())), "Marketplace terminated.");
    }

    /** Add a custom domain (plan feature CUSTOM_DOMAIN). It routes after verification. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/domains")
    public ApiResponse<TenantResponse> addDomain(@PathVariable UUID tenantId, @Valid @RequestBody DomainRequest body) {
        return ApiResponse.ok(TenantResponse.from(tenants.addDomain(tenantId, body.host())), "Domain added; verify it to start routing.");
    }

    /** Mark a domain verified once its DNS TXT record {@code _mvm-verify.<host>} holds the token. SUPER_ADMIN only. */
    @PostMapping("/tenants/{tenantId}/domains/{host}/verify")
    public ApiResponse<TenantResponse> verifyDomain(@PathVariable UUID tenantId,
                                                    @PathVariable @Pattern(regexp = com.multivendor.marketplace.tenant.web.dto.TenantDtos.HOST) String host) {
        return ApiResponse.ok(TenantResponse.from(tenants.verifyDomain(tenantId, host)), "Domain verified.");
    }

    /** Stop routing a domain to this marketplace. SUPER_ADMIN only. */
    @DeleteMapping("/tenants/{tenantId}/domains/{host}")
    public ApiResponse<TenantResponse> removeDomain(@PathVariable UUID tenantId,
                                                    @PathVariable @Pattern(regexp = com.multivendor.marketplace.tenant.web.dto.TenantDtos.HOST) String host) {
        return ApiResponse.ok(TenantResponse.from(tenants.removeDomain(tenantId, host)), "Domain removed.");
    }
}
