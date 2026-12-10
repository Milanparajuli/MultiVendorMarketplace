package com.multivendor.marketplace.tenant.plan;

import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.Quota;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.tenant.TenancyErrorCode;
import com.multivendor.marketplace.tenant.tenant.EntitlementsChanges;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Plans and what they include. Changing a plan changes every marketplace on it, immediately. */
@Service
public class PlanService {

    private final PlanRepository plans;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final EntitlementsChanges changes;

    public PlanService(PlanRepository plans, JdbcClient jdbc, AuditTrail audit, EntitlementsChanges changes) {
        this.plans = plans;
        this.jdbc = jdbc;
        this.audit = audit;
        this.changes = changes;
    }

    /** @param settings the plan's own values (canonical, see {@link #normalize}); a setting left out uses its default */
    public record PlanTerms(String name, String description, BigDecimal monthlyPrice, boolean active,
                            Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings) {
    }

    public record PlanDetails(Plan plan, Set<Feature> features, Map<Quota, Long> limits, Map<Setting, String> settings, long tenantCount) {
    }

    /**
     * Each value checked against its setting's type and bounds and put in canonical form.
     *
     * @param field where the values came from, for the error ({@code settings} or {@code value})
     */
    public static Map<Setting, String> normalize(Map<Setting, String> raw, String field) {
        Map<Setting, String> out = new EnumMap<>(Setting.class);
        if (raw != null) {
            raw.forEach((setting, value) -> out.put(setting, normalize(setting, value, field + "." + setting.name())));
        }
        return out;
    }

    public static String normalize(Setting setting, String value, String field) {
        try {
            return setting.normalize(value);
        } catch (IllegalArgumentException ex) {
            throw BusinessException.invalidField(field, "Setting", ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<PlanDetails> list() {
        return plans.findAllByOrderByMonthlyPriceAscCodeAsc().stream().map(this::details).toList();
    }

    @Transactional(readOnly = true)
    public PlanDetails get(UUID id) {
        return details(load(id));
    }

    @Transactional
    public PlanDetails create(String code, PlanTerms terms) {
        if (plans.existsByCode(code)) {
            throw new BusinessException(TenancyErrorCode.PLAN_CODE_TAKEN);
        }
        Map<Setting, String> settings = normalize(terms.settings(), "settings");
        Plan plan = plans.saveAndFlush(new Plan(code, terms.name(), terms.description(), terms.monthlyPrice(), terms.active()));
        writeContents(plan.getId(), terms, settings);
        audit.record("PLAN_CREATED", "PLAN", plan.getId(), Map.of("code", code, "features", terms.features().toString(),
                "limits", terms.limits().toString(), "settings", settings.toString()));
        return details(plan);
    }

    /** New terms apply to every marketplace on the plan; their services are told at once. */
    @Transactional
    public PlanDetails update(UUID id, PlanTerms terms) {
        Map<Setting, String> settings = normalize(terms.settings(), "settings");
        Plan plan = load(id);
        plan.update(terms.name(), terms.description(), terms.monthlyPrice(), terms.active());
        writeContents(id, terms, settings);
        audit.record("PLAN_UPDATED", "PLAN", id, Map.of("features", terms.features().toString(), "limits", terms.limits().toString(),
                "settings", settings.toString(), "active", terms.active()));
        jdbc.sql("select id from tenants where plan_id = :id and status <> 'TERMINATED'").param("id", id).query(UUID.class).list()
                .forEach(changes::changed);
        return details(plan);
    }

    public Plan load(UUID id) {
        return plans.findById(id).orElseThrow(() -> new BusinessException(TenancyErrorCode.PLAN_NOT_FOUND));
    }

    public Set<Feature> features(UUID planId) {
        Set<Feature> out = EnumSet.noneOf(Feature.class);
        jdbc.sql("select feature from plan_features where plan_id = :id").param("id", planId).query(String.class).list()
                .forEach(f -> out.add(Feature.valueOf(f)));
        return out;
    }

    public Map<Quota, Long> limits(UUID planId) {
        Map<Quota, Long> out = new EnumMap<>(Quota.class);
        jdbc.sql("select quota, limit_value from plan_limits where plan_id = :id").param("id", planId)
                .query((rs, n) -> Map.entry(Quota.valueOf(rs.getString(1)), rs.getLong(2))).list()
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    /** The plan's own setting values (canonical); settings absent use their defaults. */
    public Map<Setting, String> settings(UUID planId) {
        Map<Setting, String> out = new EnumMap<>(Setting.class);
        jdbc.sql("select setting, value from plan_settings where plan_id = :id").param("id", planId)
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getString(2))).list()
                .forEach(e -> known(e.getKey()).ifPresent(s -> out.put(s, e.getValue())));
        return out;
    }

    /** A setting stored by a newer release and since removed is ignored rather than breaking every marketplace. */
    static java.util.Optional<Setting> known(String name) {
        try {
            return java.util.Optional.of(Setting.valueOf(name));
        } catch (IllegalArgumentException ex) {
            return java.util.Optional.empty();
        }
    }

    private void writeContents(UUID planId, PlanTerms terms, Map<Setting, String> settings) {
        jdbc.sql("delete from plan_features where plan_id = :id").param("id", planId).update();
        jdbc.sql("delete from plan_limits where plan_id = :id").param("id", planId).update();
        jdbc.sql("delete from plan_settings where plan_id = :id").param("id", planId).update();
        settings.forEach((setting, value) -> jdbc.sql("insert into plan_settings (plan_id, setting, value) values (:id, :s, :v)")
                .param("id", planId).param("s", setting.name()).param("v", value).update());
        for (Feature feature : terms.features()) {
            jdbc.sql("insert into plan_features (plan_id, feature) values (:id, :f)").param("id", planId).param("f", feature.name()).update();
        }
        terms.limits().forEach((quota, limit) -> jdbc.sql("insert into plan_limits (plan_id, quota, limit_value) values (:id, :q, :l)")
                .param("id", planId).param("q", quota.name()).param("l", limit).update());
    }

    private PlanDetails details(Plan plan) {
        long tenants = jdbc.sql("select count(*) from tenants where plan_id = :id and status <> 'TERMINATED'")
                .param("id", plan.getId()).query(Long.class).single();
        return new PlanDetails(plan, features(plan.getId()), limits(plan.getId()), settings(plan.getId()), tenants);
    }
}
