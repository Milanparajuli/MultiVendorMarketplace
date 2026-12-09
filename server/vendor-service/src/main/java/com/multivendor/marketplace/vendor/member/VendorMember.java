package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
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

/** A person's membership in a vendor team, with the permissions they hold there. */
@Entity
@Table(name = "vendor_members")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VendorMember extends BaseEntity {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "user_email", nullable = false, length = 254)
    private String userEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false, length = 20)
    private MemberRole role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MemberStatus status;

    @Column(name = "added_by", nullable = false, updatable = false, length = 100)
    private String addedBy;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "vendor_member_permissions", joinColumns = @JoinColumn(name = "member_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 40)
    private Set<VendorPermission> permissions = new HashSet<>();

    private VendorMember(UUID vendorId, UUID userId, String userEmail, MemberRole role, Set<VendorPermission> permissions,
                         String addedBy) {
        this.vendorId = vendorId;
        this.userId = userId;
        this.userEmail = userEmail;
        this.role = role;
        this.status = MemberStatus.ACTIVE;
        this.addedBy = addedBy;
        this.permissions.addAll(permissions);
    }

    public static VendorMember owner(UUID vendorId, UUID userId, String email) {
        return new VendorMember(vendorId, userId, email, MemberRole.OWNER, VendorPermission.all(), userId.toString());
    }

    public static VendorMember staff(UUID vendorId, UUID userId, String email, Set<VendorPermission> permissions, String addedBy) {
        requireStaffPermissions(permissions);
        return new VendorMember(vendorId, userId, email, MemberRole.STAFF, permissions, addedBy);
    }

    public Set<VendorPermission> getPermissions() {
        return permissions.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }

    public boolean isActive() {
        return status == MemberStatus.ACTIVE;
    }

    public boolean has(VendorPermission permission) {
        return isActive() && permissions.contains(permission);
    }

    public void changePermissions(Set<VendorPermission> newPermissions) {
        requireStaffMember();
        requireStaffPermissions(newPermissions);
        permissions.clear();
        permissions.addAll(newPermissions);
    }

    public void remove() {
        requireStaffMember();
        status = MemberStatus.REMOVED;
        permissions.clear();
    }

    private void requireStaffMember() {
        if (role == MemberRole.OWNER) {
            throw new BusinessException(VendorErrorCode.OWNER_MEMBERSHIP_LOCKED);
        }
    }

    /** Rejects owner-only permissions; call before any side effect of adding staff. */
    public static void requireStaffPermissions(Set<VendorPermission> permissions) {
        if (permissions.stream().anyMatch(VendorPermission.OWNER_ONLY::contains)) {
            throw new BusinessException(VendorErrorCode.PERMISSION_NOT_ASSIGNABLE);
        }
    }
}
