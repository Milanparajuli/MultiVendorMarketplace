package com.multivendor.marketplace.tenant.web.dto;

import com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.tenant.plan.PlanService;
import com.multivendor.marketplace.tenant.tenant.Tenant;
import com.multivendor.marketplace.tenant.tenant.TenantAdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class TenantDtos {

    public static final String SAFE_TEXT = "^[^<>\\p{Cntrl}]*$";
    public static final String PHONE = "^\\+?[0-9]{7,15}$";
    public static final String SLUG = "^[a-z][a-z0-9-]{1,38}[a-z0-9]$";
    public static final String PLAN_CODE = "^[A-Z][A-Z0-9_]{1,39}$";
    public static final String HOST = "^(?=.{4,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$";

    private TenantDtos() {
    }

    // ---- plans ----------------------------------------------------------------------------------------------

    /**
     * @param limits   quota limits; a quota left out is unlimited
     * @param settings the plan's business rules (see the catalogue for types and bounds); a setting left out uses its default
     */
    public record PlanRequest(
            @NotBlank @Pattern(regexp = PLAN_CODE) String code,
            @NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
            @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String description,
            @NotNull @DecimalMin("0") @Digits(integer = 10, fraction = 2) BigDecimal monthlyPrice,
            boolean active,
            @NotNull Set<Feature> features,
            @NotNull Map<Quota, @NotNull @Min(0) Long> limits,
            Map<Setting, @NotBlank @Size(max = 64) String> settings) {

        public PlanService.PlanTerms terms() {
            return new PlanService.PlanTerms(name.strip(), description == null || description.isBlank() ? null : description.strip(),
                    monthlyPrice, active, features, limits, settings == null ? Map.of() : settings);
        }
    }

    public record PlanResponse(UUID id, String code, String name, String description, BigDecimal monthlyPrice, boolean active,
                               Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings, long tenantCount) {

        public static PlanResponse from(PlanService.PlanDetails d) {
            return new PlanResponse(d.plan().getId(), d.plan().getCode(), d.plan().getName(), d.plan().getDescription(),
                    d.plan().getMonthlyPrice(), d.plan().isActive(), d.features(), d.limits(), d.settings(), d.tenantCount());
        }
    }

    /** One entry of the feature catalogue. {@code requires}: only effective while that feature is on. */
    public record FeatureInfo(Feature feature, Feature requires, String description) {
    }

    public record QuotaInfo(Quota quota, boolean monthly, String description) {
    }

    /**
     * One business rule: DURATION values are ISO-8601 (PT30M, PT24H, P2D), MONEY in rupees, ZONE a time zone id.
     * {@code min} and {@code max} bound what can be set.
     */
    public record SettingInfo(Setting setting, Setting.Type type, String defaultValue, String min, String max, String description) {
    }

    public record Catalogue(List<FeatureInfo> features, List<QuotaInfo> quotas, List<SettingInfo> settings) {
    }

    // ---- tenants --------------------------------------------------------------------------------------------

    public record ProfileRequest(
            @NotBlank @Size(max = 120) @Pattern(regexp = SAFE_TEXT) String name,
            @NotBlank @Size(max = 200) @Pattern(regexp = SAFE_TEXT) String legalName,
            @NotBlank @Email @Size(max = 254) String contactEmail,
            @NotBlank @Pattern(regexp = PHONE, message = "must be a valid phone number, e.g. +9779812345678") String contactPhone) {

        public Tenant.Profile profile() {
            return new Tenant.Profile(name.strip(), legalName.strip(), contactEmail.strip().toLowerCase(java.util.Locale.ROOT), contactPhone.strip());
        }
    }

    /**
     * The marketplace's first administrator. The password follows the sign-up rules (10 to 64 characters, a letter
     * and a digit) and is stored only as a hash; give it to the administrator over a secure channel.
     */
    public record FirstAdminRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 120) @Pattern(regexp = SAFE_TEXT) String fullName,
            @NotBlank @Pattern(regexp = PHONE, message = "must be a valid phone number, e.g. +9779812345678") String phone,
            @NotBlank @Size(min = 10, max = 64) @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*[0-9]).*$", message = "needs at least one letter and one digit") String password) {

        @Override
        public String toString() {
            return "FirstAdminRequest[email=" + email + ", password=***]";
        }
    }

    /** @param slug the marketplace's address: {@code <slug>.<platform domain>}; cannot be changed later */
    public record CreateTenantRequest(
            @NotBlank @Pattern(regexp = SLUG, message = "3 to 40 lower-case letters, digits or '-', starting with a letter") String slug,
            @NotNull @Valid ProfileRequest profile,
            @NotBlank @Pattern(regexp = PLAN_CODE) String planCode,
            @NotNull @Valid FirstAdminRequest admin,
            @NotNull @Valid DatabaseRequest database) {
    }

    /**
     * The marketplace's database: its name is always {@code mvm_t_<slug>}; the password is generated and never shown.
     *
     * @param username       the marketplace's database login, owner of its database only
     * @param platformServer true or absent: this platform's database server; false: {@code jdbcUrl} with that server's admin login
     * @param adminUsername  only for another server: a login with CREATEDB and CREATEROLE there
     */
    public record DatabaseRequest(
            @NotBlank @Size(max = 63) String username,
            Boolean platformServer,
            @Size(max = 400) String jdbcUrl,
            @Size(max = 63) String adminUsername,
            @Size(max = 200) String adminPassword) {

        public MarketplaceDatabaseService.ServerChoice server() {
            return platformServer == null || platformServer ? MarketplaceDatabaseService.ServerChoice.platform()
                    : new MarketplaceDatabaseService.ServerChoice(false, jdbcUrl, adminUsername, adminPassword);
        }

        @Override
        public String toString() {
            return "DatabaseRequest[username=" + username + ", platformServer=" + platformServer + ", jdbcUrl=" + jdbcUrl
                    + ", adminUsername=" + adminUsername + ", adminPassword=***]";
        }
    }

    public record ChangePlanRequest(@NotBlank @Pattern(regexp = PLAN_CODE) String planCode,
                                    @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    /** @param expiresAt optional; after it the plan decides again */
    public record FeatureOverrideRequest(boolean enabled, Instant expiresAt,
                                         @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    /** @param limit null: unlimited for this marketplace */
    public record LimitOverrideRequest(@Min(0) Long limit, Instant expiresAt,
                                       @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    /** @param value in the setting's form (see the catalogue); expiresAt optional, after it the plan decides again */
    public record SettingOverrideRequest(@NotBlank @Size(max = 64) String value, Instant expiresAt,
                                         @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    public record StatusRequest(@NotBlank @Size(min = 5, max = 500) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    public record DomainRequest(@NotBlank @Pattern(regexp = HOST, message = "must be a domain name such as shop.example.com") String host) {
    }

    public record TenantResponse(UUID id, String slug, String name, String legalName, String contactEmail, String contactPhone,
                                 TenantStatus status, String statusReason, Instant createdAt, Instant activatedAt,
                                 PlanSummary plan, EntitlementsView entitlements, List<TenantAdminService.Override> overrides,
                                 List<String> readyServices, List<String> pendingServices, List<TenantAdminService.Domain> domains,
                                 MarketplaceDatabaseService.DatabaseView database) {

        public static TenantResponse from(TenantAdminService.TenantDetails d) {
            Tenant t = d.tenant();
            return new TenantResponse(t.getId(), t.getSlug(), t.getName(), t.getLegalName(), t.getContactEmail(), t.getContactPhone(),
                    t.getStatus(), t.getStatusReason(), t.getCreatedAt(), t.getActivatedAt(),
                    new PlanSummary(d.plan().getId(), d.plan().getCode(), d.plan().getName()), EntitlementsView.from(d.entitlements()),
                    d.overrides(), d.readyServices(), d.pendingServices(), d.domains(), d.database());
        }
    }

    public record PlanSummary(UUID id, String code, String name) {
    }

    /** What the marketplace may do now. {@code limits}: a quota absent here is unlimited. {@code settings}: every rule's value now. */
    public record EntitlementsView(long version, Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings) {

        public static EntitlementsView from(Entitlements e) {
            return new EntitlementsView(e.version(), e.features(), e.limits(), e.allSettings());
        }
    }

    /** The marketplace as its own users and frontend see it. */
    public record CurrentTenantResponse(UUID id, String slug, String name, TenantStatus status, Set<Feature> features,
                                        Map<Quota, Long> limits) {

        public static CurrentTenantResponse from(Entitlements e) {
            return new CurrentTenantResponse(e.tenantId(), e.slug(), e.name(), e.status(), e.features(), e.limits());
        }
    }
}
