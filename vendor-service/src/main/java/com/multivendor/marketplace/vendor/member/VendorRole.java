package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * A store's own named set of permissions ("Warehouse clerk"), given to team members. Changing a role changes what
 * everyone holding it may do, from their next request.
 */
@Entity
@Table(name = "vendor_roles")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VendorRole extends BaseEntity {

    /** A store may define at most this many roles. */
    public static final int MAX_PER_VENDOR = 30;

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "name", nullable = false, length = 60)
    private String name;

    @Column(name = "description", length = 300)
    private String description;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "vendor_role_permissions", joinColumns = @JoinColumn(name = "role_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 40)
    private Set<VendorPermission> permissions = new HashSet<>();

    public VendorRole(UUID vendorId, String name, String description, Set<VendorPermission> permissions, UUID createdBy) {
        this.vendorId = vendorId;
        this.createdBy = createdBy;
        change(name, description, permissions);
    }

    public void change(String name, String description, Set<VendorPermission> permissions) {
        VendorMember.requireStaffPermissions(permissions);
        this.name = name;
        this.description = description;
        this.permissions.clear();
        this.permissions.addAll(permissions);
    }

    public Set<VendorPermission> getPermissions() {
        return permissions.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }
}
