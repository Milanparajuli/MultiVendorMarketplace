package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.Entitlements;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.tenant.TenancyErrorCode;
import com.multivendor.marketplace.tenant.config.TenancyAdminProperties;
import com.multivendor.marketplace.tenant.plan.Plan;
import com.multivendor.marketplace.tenant.plan.PlanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** The super-admin's work on marketplaces. Every change is audited; every change to rights is announced. */
@Service
public class TenantAdminService {

    private static final Logger log = LoggerFactory.getLogger(TenantAdminService.class);
    public static final String CREATED = "tenant.created";

    private final TenantRepository tenants;
    private final PlanService plans;
    private final TenantDirectory directory;
    private final EntitlementsChanges changes;
    private final OutboxPublisher outbox;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final TenancyAdminProperties properties;
    private final Clock clock;
    private final PasswordEncoder passwords = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService databases;

    public TenantAdminService(TenantRepository tenants, PlanService plans, TenantDirectory directory, EntitlementsChanges changes,
                              OutboxPublisher outbox, JdbcClient jdbc, AuditTrail audit, TenancyAdminProperties properties, Clock clock,
                              com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService databases) {
        this.databases = databases;
        this.tenants = tenants;
        this.plans = plans;
        this.directory = directory;
        this.changes = changes;
        this.outbox = outbox;
        this.jdbc = jdbc;
        this.audit = audit;
        this.properties = properties;
        this.clock = clock;
    }

    /** The marketplace's first administrator. The password is hashed here and never stored or sent in clear. */
    public record FirstAdmin(String email, String fullName, String phone, String password) {
    }

    public record TenantDetails(Tenant tenant, Plan plan, Entitlements entitlements, List<Override> overrides,
                                List<String> readyServices, List<String> pendingServices, List<Domain> domains,
                                com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService.DatabaseView database) {
    }

    public record Override(String kind, String name, String value, Instant expiresAt, String reason, String setBy, Instant setAt) {
    }

    public record Domain(String host, String verificationToken, Instant verifiedAt) {
    }

    @Transactional
    public TenantDetails create(String slug, Tenant.Profile profile, String planCode, FirstAdmin admin, String databaseUsername,
                                com.multivendor.marketplace.tenant.database.MarketplaceDatabaseService.ServerChoice server) {
        String normalized = slug.toLowerCase(java.util.Locale.ROOT);
        if (properties.reservedSlugs().contains(normalized)) {
            throw new BusinessException(TenancyErrorCode.SLUG_RESERVED);
        }
        if (tenants.existsBySlug(normalized)) {
            throw new BusinessException(TenancyErrorCode.SLUG_TAKEN);
        }
        Plan plan = activePlan(planCode);
        Tenant tenant;
        try {
            tenant = tenants.saveAndFlush(new Tenant(normalized, profile, plan.getId()));
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(TenancyErrorCode.SLUG_TAKEN);
        }
        history(tenant.getId(), null, TenantStatus.PROVISIONING, "Created");
        // Its database and login are checked and recorded now; they are created right after the commit.
        databases.plan(tenant.getId(), normalized, databaseUsername, server);
        Map<String, Object> firstAdmin = new LinkedHashMap<>();
        firstAdmin.put("email", admin.email().trim().toLowerCase(java.util.Locale.ROOT));
        firstAdmin.put("fullName", admin.fullName().trim());
        firstAdmin.put("phone", admin.phone().trim());
        firstAdmin.put("passwordHash", passwords.encode(admin.password()));
        UUID id = tenant.getId();
        TenantContext.run(id.toString(), () -> outbox.publish(CREATED, id, Map.of("tenantId", id, "slug", normalized,
                "name", profile.name(), "admin", firstAdmin)));
        audit.record("TENANT_CREATED", "TENANT", id, Map.of("slug", normalized, "plan", plan.getCode(), "adminEmail", firstAdmin.get("email")));
        return details(tenant);
    }

    @Transactional(readOnly = true)
    public TenantDetails get(UUID id) {
        return details(load(id));
    }

    @Transactional
    public TenantDetails updateProfile(UUID id, Tenant.Profile profile) {
        Tenant tenant = load(id);
        tenant.update(profile);
        audit.record("TENANT_PROFILE_UPDATED", "TENANT", id, Map.of("name", profile.name()));
        changes.changed(id);
        return details(tenant);
    }

    @Transactional
    public TenantDetails changePlan(UUID id, String planCode, String reason) {
        Tenant tenant = load(id);
        Plan plan = activePlan(planCode);
        UUID previous = tenant.getPlanId();
        tenant.changePlan(plan.getId());
        audit.record("TENANT_PLAN_CHANGED", "TENANT", id, Map.of("from", previous, "to", plan.getCode(), "reason", reason));
        changes.changed(id);
        return details(tenant);
    }

    /** Switches a feature on or off for this marketplace only, whatever its plan says; optionally until a date. */
    @Transactional
    public TenantDetails overrideFeature(UUID id, Feature feature, boolean enabled, Instant expiresAt, String reason) {
        Tenant tenant = load(id);
        jdbc.sql("""
                        insert into tenant_feature_overrides (tenant_id, feature, enabled, expires_at, reason, set_by, set_at)
                        values (:id, :feature, :enabled, :expires, :reason, :by, :now)
                        on conflict (tenant_id, feature) do update set enabled = excluded.enabled, expires_at = excluded.expires_at,
                            reason = excluded.reason, set_by = excluded.set_by, set_at = excluded.set_at
                        """)
                .param("id", id).param("feature", feature.name()).param("enabled", enabled)
                .param("expires", expiresAt == null ? null : Timestamp.from(expiresAt)).param("reason", reason)
                .param("by", CurrentUser.actorOrSystem()).param("now", Timestamp.from(clock.instant()))
                .update();
        audit.record("TENANT_FEATURE_OVERRIDDEN", "TENANT", id, Map.of("feature", feature.name(), "enabled", enabled,
                "expiresAt", String.valueOf(expiresAt), "reason", reason));
        changes.changed(id);
        return details(tenant);
    }

    @Transactional
    public TenantDetails clearFeature(UUID id, Feature feature) {
        Tenant tenant = load(id);
        if (jdbc.sql("delete from tenant_feature_overrides where tenant_id = :id and feature = :f")
                .param("id", id).param("f", feature.name()).update() > 0) {
            audit.record("TENANT_FEATURE_OVERRIDE_REMOVED", "TENANT", id, Map.of("feature", feature.name()));
            changes.changed(id);
        }
        return details(tenant);
    }

    /** @param limit null: unlimited for this marketplace */
    @Transactional
    public TenantDetails overrideLimit(UUID id, Quota quota, Long limit, Instant expiresAt, String reason) {
        Tenant tenant = load(id);
        jdbc.sql("""
                        insert into tenant_limit_overrides (tenant_id, quota, limit_value, expires_at, reason, set_by, set_at)
                        values (:id, :quota, :limit, :expires, :reason, :by, :now)
                        on conflict (tenant_id, quota) do update set limit_value = excluded.limit_value, expires_at = excluded.expires_at,
                            reason = excluded.reason, set_by = excluded.set_by, set_at = excluded.set_at
                        """)
                .param("id", id).param("quota", quota.name()).param("limit", limit)
                .param("expires", expiresAt == null ? null : Timestamp.from(expiresAt)).param("reason", reason)
                .param("by", CurrentUser.actorOrSystem()).param("now", Timestamp.from(clock.instant()))
                .update();
        audit.record("TENANT_LIMIT_OVERRIDDEN", "TENANT", id, Map.of("quota", quota.name(), "limit", String.valueOf(limit), "reason", reason));
        changes.changed(id);
        return details(tenant);
    }

    @Transactional
    public TenantDetails clearLimit(UUID id, Quota quota) {
        Tenant tenant = load(id);
        if (jdbc.sql("delete from tenant_limit_overrides where tenant_id = :id and quota = :q")
                .param("id", id).param("q", quota.name()).update() > 0) {
            audit.record("TENANT_LIMIT_OVERRIDE_REMOVED", "TENANT", id, Map.of("quota", quota.name()));
            changes.changed(id);
        }
        return details(tenant);
    }

    /**
     * Gives this marketplace its own value of a business rule, whatever its plan says; optionally until a date.
     * Applies from now on in every service (within seconds); what was already decided keeps its value.
     */
    @Transactional
    public TenantDetails overrideSetting(UUID id, Setting setting, String value, Instant expiresAt, String reason) {
        Tenant tenant = load(id);
        String canonical = PlanService.normalize(setting, value, "value");
        String before = directory.effective(tenant).setting(setting);
        jdbc.sql("""
                        insert into tenant_setting_overrides (tenant_id, setting, value, expires_at, reason, set_by, set_at)
                        values (:id, :setting, :value, :expires, :reason, :by, :now)
                        on conflict (tenant_id, setting) do update set value = excluded.value, expires_at = excluded.expires_at,
                            reason = excluded.reason, set_by = excluded.set_by, set_at = excluded.set_at
                        """)
                .param("id", id).param("setting", setting.name()).param("value", canonical)
                .param("expires", expiresAt == null ? null : Timestamp.from(expiresAt)).param("reason", reason)
                .param("by", CurrentUser.actorOrSystem()).param("now", Timestamp.from(clock.instant()))
                .update();
        audit.record("TENANT_SETTING_OVERRIDDEN", "TENANT", id, Map.of("setting", setting.name(), "from", before, "to", canonical,
                "expiresAt", String.valueOf(expiresAt), "reason", reason));
        changes.changed(id);
        return details(tenant);
    }

    @Transactional
    public TenantDetails clearSetting(UUID id, Setting setting) {
        Tenant tenant = load(id);
        if (jdbc.sql("delete from tenant_setting_overrides where tenant_id = :id and setting = :s")
                .param("id", id).param("s", setting.name()).update() > 0) {
            audit.record("TENANT_SETTING_OVERRIDE_REMOVED", "TENANT", id, Map.of("setting", setting.name()));
            changes.changed(id);
        }
        return details(tenant);
    }

    /** SUSPENDED, ACTIVE (reinstate, or paid after OVERDUE), OVERDUE, TERMINATED. Services learn it at once. */
    @Transactional
    public TenantDetails changeStatus(UUID id, TenantStatus target, String reason) {
        if (target == TenantStatus.PROVISIONING) {
            throw new BusinessException(TenancyErrorCode.INVALID_TENANT_TRANSITION);
        }
        Tenant tenant = load(id);
        if (tenant.getStatus() == TenantStatus.PROVISIONING && target == TenantStatus.ACTIVE) {
            throw new BusinessException(TenancyErrorCode.INVALID_TENANT_TRANSITION);
        }
        TenantStatus previous = tenant.moveTo(target, reason, clock.instant());
        history(id, previous, target, reason);
        audit.record("TENANT_STATUS_CHANGED", "TENANT", id, Map.of("from", previous.name(), "to", target.name(), "reason", reason));
        changes.changed(id);
        return details(tenant);
    }

    /** A service has prepared its data for the tenant. When the last one has, the marketplace opens. */
    @Transactional
    public void serviceReady(UUID id, String service) {
        if (!properties.services().contains(service)) {
            throw new BusinessException(TenancyErrorCode.UNKNOWN_SERVICE);
        }
        Tenant tenant = tenants.lock(id).orElseThrow(() -> new BusinessException(TenantErrorCode.TENANT_NOT_FOUND));
        jdbc.sql("""
                        insert into tenant_service_readiness (tenant_id, service, ready_at) values (:id, :service, :now)
                        on conflict do nothing
                        """)
                .param("id", id).param("service", service).param("now", Timestamp.from(clock.instant())).update();
        if (tenant.getStatus() == TenantStatus.PROVISIONING && readyServices(id).containsAll(properties.services())) {
            tenant.moveTo(TenantStatus.ACTIVE, null, clock.instant());
            history(id, TenantStatus.PROVISIONING, TenantStatus.ACTIVE, "All services ready");
            audit.recordAs(service, "TENANT_ACTIVATED", "TENANT", id, Map.of());
            changes.changed(id);
            log.info("Marketplace {} ({}) is ready", tenant.getSlug(), id);
        }
    }

    /** Adds a custom domain; it routes only after its DNS TXT record proves ownership (verification). */
    @Transactional
    public TenantDetails addDomain(UUID id, String host) {
        Tenant tenant = load(id);
        if (!directory.effective(tenant).has(Feature.CUSTOM_DOMAIN)) {
            throw com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements.notInPlan(Feature.CUSTOM_DOMAIN);
        }
        String token = HexFormat.of().formatHex(bytes(16));
        try {
            jdbc.sql("insert into tenant_domains (host, tenant_id, verification_token, created_at) values (:host, :id, :token, :now)")
                    .param("host", host).param("id", id).param("token", token).param("now", Timestamp.from(clock.instant())).update();
        } catch (DataIntegrityViolationException ex) {
            throw new BusinessException(TenancyErrorCode.DOMAIN_TAKEN);
        }
        audit.record("TENANT_DOMAIN_ADDED", "TENANT", id, Map.of("host", host));
        return details(tenant);
    }

    /**
     * Marks a domain verified. Checking the DNS TXT record ({@code _mvm-verify.<host>} = token) is done by the
     * operator until automatic DNS checks are added.
     */
    @Transactional
    public TenantDetails verifyDomain(UUID id, String host) {
        Tenant tenant = load(id);
        if (jdbc.sql("update tenant_domains set verified_at = :now where host = :host and tenant_id = :id and verified_at is null")
                .param("now", Timestamp.from(clock.instant())).param("host", host).param("id", id).update() > 0) {
            audit.record("TENANT_DOMAIN_VERIFIED", "TENANT", id, Map.of("host", host));
        }
        return details(tenant);
    }

    @Transactional
    public TenantDetails removeDomain(UUID id, String host) {
        Tenant tenant = load(id);
        if (jdbc.sql("delete from tenant_domains where host = :host and tenant_id = :id").param("host", host).param("id", id).update() > 0) {
            audit.record("TENANT_DOMAIN_REMOVED", "TENANT", id, Map.of("host", host));
        }
        return details(tenant);
    }

    /** Overrides that have run out are removed and their marketplaces' services told, every minute. */
    @Scheduled(fixedDelayString = "${mvm.tenant.override-expiry-interval:PT1M}", initialDelayString = "${mvm.tenant.override-expiry-initial-delay:PT20S}")
    @Transactional
    public void expireOverrides() {
        Timestamp now = Timestamp.from(clock.instant());
        List<UUID> affected = jdbc.sql("""
                        with f as (delete from tenant_feature_overrides where expires_at <= :now returning tenant_id),
                             l as (delete from tenant_limit_overrides where expires_at <= :now returning tenant_id),
                             s as (delete from tenant_setting_overrides where expires_at <= :now returning tenant_id)
                        select distinct tenant_id from (select tenant_id from f union all select tenant_id from l
                                                        union all select tenant_id from s) x
                        """)
                .param("now", now).query(UUID.class).list();
        for (UUID id : affected) {
            audit.recordAs("system", "TENANT_OVERRIDES_EXPIRED", "TENANT", id, Map.of());
            changes.changed(id);
        }
    }

    private Plan activePlan(String code) {
        Plan plan = plans.list().stream().map(PlanService.PlanDetails::plan).filter(p -> p.getCode().equals(code)).findFirst()
                .orElseThrow(() -> new BusinessException(TenancyErrorCode.PLAN_NOT_FOUND));
        if (!plan.isActive()) {
            throw new BusinessException(TenancyErrorCode.PLAN_NOT_ACTIVE);
        }
        return plan;
    }

    private Tenant load(UUID id) {
        return tenants.findById(id).orElseThrow(() -> new BusinessException(TenantErrorCode.TENANT_NOT_FOUND));
    }

    private List<String> readyServices(UUID id) {
        return jdbc.sql("select service from tenant_service_readiness where tenant_id = :id order by service")
                .param("id", id).query(String.class).list();
    }

    private void history(UUID id, TenantStatus from, TenantStatus to, String reason) {
        jdbc.sql("""
                        insert into tenant_status_history (id, tenant_id, from_status, to_status, reason, actor, changed_at)
                        values (:hid, :id, :from, :to, :reason, :actor, :now)
                        """)
                .param("hid", UuidV7.generate()).param("id", id).param("from", from == null ? null : from.name())
                .param("to", to.name()).param("reason", reason).param("actor", CurrentUser.actorOrSystem())
                .param("now", Timestamp.from(clock.instant())).update();
    }

    private byte[] bytes(int n) {
        byte[] b = new byte[n];
        random.nextBytes(b);
        return b;
    }

    private TenantDetails details(Tenant tenant) {
        UUID id = tenant.getId();
        List<Override> overrides = new java.util.ArrayList<>();
        jdbc.sql("select feature, enabled, expires_at, reason, set_by, set_at from tenant_feature_overrides where tenant_id = :id order by feature")
                .param("id", id).query((rs, n) -> new Override("FEATURE", rs.getString(1), String.valueOf(rs.getBoolean(2)),
                        ts(rs.getTimestamp(3)), rs.getString(4), rs.getString(5), ts(rs.getTimestamp(6)))).list().forEach(overrides::add);
        jdbc.sql("select quota, limit_value, expires_at, reason, set_by, set_at from tenant_limit_overrides where tenant_id = :id order by quota")
                .param("id", id).query((rs, n) -> new Override("LIMIT", rs.getString(1),
                        rs.getObject(2) == null ? "UNLIMITED" : String.valueOf(rs.getLong(2)),
                        ts(rs.getTimestamp(3)), rs.getString(4), rs.getString(5), ts(rs.getTimestamp(6)))).list().forEach(overrides::add);
        jdbc.sql("select setting, value, expires_at, reason, set_by, set_at from tenant_setting_overrides where tenant_id = :id order by setting")
                .param("id", id).query((rs, n) -> new Override("SETTING", rs.getString(1), rs.getString(2),
                        ts(rs.getTimestamp(3)), rs.getString(4), rs.getString(5), ts(rs.getTimestamp(6)))).list().forEach(overrides::add);
        List<String> ready = readyServices(id);
        List<String> pending = properties.services().stream().filter(s -> !ready.contains(s)).toList();
        List<Domain> domains = jdbc.sql("select host, verification_token, verified_at from tenant_domains where tenant_id = :id order by host")
                .param("id", id).query((rs, n) -> new Domain(rs.getString(1), rs.getString(2), ts(rs.getTimestamp(3)))).list();
        return new TenantDetails(tenant, plans.load(tenant.getPlanId()), directory.effective(tenant), overrides, ready, pending, domains,
                databases.describe(id).orElse(null));
    }

    private static Instant ts(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
