package com.multivendor.marketplace.tenant.tenant;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.tenant.TenancyErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A marketplace on the platform. */
@Entity
@Table(name = "tenants")
public class Tenant extends BaseEntity {

    /** Allowed status changes; PROVISIONING to ACTIVE happens only when every service is ready. */
    private static final Map<TenantStatus, Set<TenantStatus>> ALLOWED = Map.of(
            TenantStatus.PROVISIONING, Set.of(TenantStatus.ACTIVE, TenantStatus.TERMINATED),
            TenantStatus.ACTIVE, Set.of(TenantStatus.OVERDUE, TenantStatus.SUSPENDED, TenantStatus.TERMINATED),
            TenantStatus.OVERDUE, Set.of(TenantStatus.ACTIVE, TenantStatus.SUSPENDED, TenantStatus.TERMINATED),
            TenantStatus.SUSPENDED, Set.of(TenantStatus.ACTIVE, TenantStatus.TERMINATED),
            TenantStatus.TERMINATED, Set.of());

    @Column(nullable = false, updatable = false)
    private String slug;
    @Column(nullable = false)
    private String name;
    @Column(name = "legal_name", nullable = false)
    private String legalName;
    @Column(name = "contact_email", nullable = false)
    private String contactEmail;
    @Column(name = "contact_phone", nullable = false)
    private String contactPhone;
    @Column(name = "plan_id", nullable = false)
    private UUID planId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TenantStatus status;
    @Column(name = "status_reason")
    private String statusReason;
    @Column(name = "entitlements_version", nullable = false)
    private long entitlementsVersion;
    @Column(name = "activated_at")
    private Instant activatedAt;

    protected Tenant() {
    }

    public Tenant(String slug, Profile profile, UUID planId) {
        this.slug = slug;
        this.planId = planId;
        this.status = TenantStatus.PROVISIONING;
        this.entitlementsVersion = 1;
        update(profile);
    }

    public record Profile(String name, String legalName, String contactEmail, String contactPhone) {
    }

    public void update(Profile profile) {
        this.name = profile.name();
        this.legalName = profile.legalName();
        this.contactEmail = profile.contactEmail();
        this.contactPhone = profile.contactPhone();
    }

    /** @return the previous status */
    TenantStatus moveTo(TenantStatus target, String reason, Instant now) {
        if (!ALLOWED.get(status).contains(target)) {
            throw new BusinessException(TenancyErrorCode.INVALID_TENANT_TRANSITION);
        }
        TenantStatus previous = status;
        status = target;
        statusReason = reason;
        if (target == TenantStatus.ACTIVE && activatedAt == null) {
            activatedAt = now;
        }
        return previous;
    }

    void changePlan(UUID planId) {
        this.planId = planId;
    }

    long nextEntitlementsVersion() {
        return ++entitlementsVersion;
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public UUID getPlanId() {
        return planId;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public long getEntitlementsVersion() {
        return entitlementsVersion;
    }

    public Instant getActivatedAt() {
        return activatedAt;
    }
}
