package com.multivendor.marketplace.catalog.commission;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.category.CategoryRepository;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Commission rules set by the marketplace's administrators, within the range the super-admin allows. Rules for
 * exactly the same store and category may not overlap in time, so which rule applies is never a guess; a more
 * specific rule simply wins over a broader one (store and category, store, category, marketplace).
 */
@Service
public class CommissionService {

    private final CommissionRuleRepository rules;
    private final CategoryRepository categories;
    private final CommissionBounds bounds;
    private final VendorAccess vendors;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public CommissionService(CommissionRuleRepository rules, CategoryRepository categories, CommissionBounds bounds, VendorAccess vendors,
                             JdbcClient jdbc, AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager) {
        this.rules = rules;
        this.categories = categories;
        this.bounds = bounds;
        this.vendors = vendors;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** @param startsAt null or past means now; @param endsAt null means until ended */
    public CommissionRule create(UUID vendorId, UUID categoryId, int rateBps, Instant startsAt, Instant endsAt, String note) {
        bounds.require(rateBps);
        if (vendorId != null) {
            vendors.vendor(vendorId);   // 404 VENDOR_NOT_FOUND; asked before any transaction opens
        }
        String actor = CurrentUser.require().id().toString();
        return tx.execute(status -> {
            Instant now = clock.instant();
            Instant from = startsAt == null || startsAt.isBefore(now) ? now : startsAt;
            if (endsAt != null && !endsAt.isAfter(from)) {
                throw BusinessException.invalidField("endsAt", "AfterStart", "must be after the start");
            }
            if (categoryId != null && !categories.existsById(categoryId)) {
                throw new BusinessException(CatalogErrorCode.CATEGORY_NOT_FOUND);
            }
            // One writer at a time per marketplace, so two overlapping rules cannot both pass the check.
            jdbc.sql("select pg_advisory_xact_lock(hashtext('catalog.commission-rules'))").query((rs, i) -> 1).list();
            if (rules.overlaps(vendorId, categoryId, from, endsAt)) {
                throw new BusinessException(CatalogErrorCode.COMMISSION_RULE_OVERLAPS);
            }
            String cleanNote = note == null || note.isBlank() ? null : note.strip();
            CommissionRule rule = rules.save(new CommissionRule(vendorId, categoryId, rateBps, from, endsAt, cleanNote, actor, now));
            Map<String, Object> details = new HashMap<>();
            details.put("vendorId", vendorId == null ? "" : vendorId.toString());
            details.put("categoryId", categoryId == null ? "" : categoryId.toString());
            details.put("rateBps", rateBps);
            details.put("startsAt", from.toString());
            details.put("endsAt", endsAt == null ? "" : endsAt.toString());
            audit.record("COMMISSION_RULE_CREATED", "COMMISSION_RULE", rule.getId(), details);
            return rule;
        });
    }

    /**
     * Ends a rule now. A rule that has not started yet is withdrawn instead (empty result): it never applied.
     * Orders already placed keep the rate they were placed with.
     */
    public Optional<CommissionRule> end(UUID ruleId) {
        String actor = CurrentUser.require().id().toString();
        return tx.execute(status -> {
            CommissionRule rule = rules.findById(ruleId).orElseThrow(() -> new BusinessException(CatalogErrorCode.COMMISSION_RULE_NOT_FOUND));
            Instant now = clock.instant();
            if (rule.hasEnded(now)) {
                throw new BusinessException(CatalogErrorCode.COMMISSION_RULE_ENDED);
            }
            if (!rule.hasStarted(now)) {
                rules.delete(rule);
                audit.record("COMMISSION_RULE_WITHDRAWN", "COMMISSION_RULE", ruleId, Map.of("rateBps", rule.getRateBps()));
                return Optional.<CommissionRule>empty();
            }
            rule.endAt(now, actor);
            audit.record("COMMISSION_RULE_ENDED", "COMMISSION_RULE", ruleId, Map.of("rateBps", rule.getRateBps()));
            return Optional.of(rule);
        });
    }
}
