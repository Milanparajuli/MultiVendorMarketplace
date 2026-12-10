package com.multivendor.marketplace.vendor.invitation;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.member.VendorMember;
import com.multivendor.marketplace.vendor.member.VendorPermission;
import com.multivendor.marketplace.vendor.member.VendorRole;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * An emailed invitation to join a store's team with chosen roles and permissions. Only the SHA-256 of the link's
 * token is kept. Accepted once, by a signed-in account with the invited email.
 */
@Entity
@Table(name = "vendor_invitations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VendorInvitation extends BaseEntity {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(name = "email", nullable = false, updatable = false, length = 254)
    private String email;

    @Getter(AccessLevel.NONE)
    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InvitationStatus status;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "invited_by", nullable = false, updatable = false)
    private UUID invitedBy;

    @Column(name = "accepted_by")
    private UUID acceptedBy;

    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @Getter(AccessLevel.NONE)
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "vendor_invitation_permissions", joinColumns = @JoinColumn(name = "invitation_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 40)
    private Set<VendorPermission> permissions = new HashSet<>();

    @Getter(AccessLevel.NONE)
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "vendor_invitation_roles", joinColumns = @JoinColumn(name = "invitation_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<VendorRole> roles = new HashSet<>();

    public VendorInvitation(UUID vendorId, String email, String tokenHash, Instant expiresAt, UUID invitedBy,
                            Set<VendorRole> roles, Set<VendorPermission> permissions) {
        VendorMember.requireStaffPermissions(permissions);
        this.vendorId = vendorId;
        this.email = email;
        this.tokenHash = tokenHash;
        this.status = InvitationStatus.PENDING;
        this.expiresAt = expiresAt;
        this.invitedBy = invitedBy;
        this.roles.addAll(roles);
        this.permissions.addAll(permissions);
    }

    public Set<VendorPermission> getPermissions() {
        return permissions.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(permissions));
    }

    public Set<VendorRole> getRoles() {
        return Collections.unmodifiableSet(roles);
    }

    /** The status a person sees: a pending invitation past its time shows as expired. */
    public InvitationStatus statusAt(Instant now) {
        return status == InvitationStatus.PENDING && !now.isBefore(expiresAt) ? InvitationStatus.EXPIRED : status;
    }

    /** Throws unless the invitation can still be accepted. */
    public void requireOpen(Instant now) {
        switch (statusAt(now)) {
            case PENDING -> { }
            case EXPIRED -> throw new BusinessException(VendorErrorCode.INVITATION_EXPIRED);
            default -> throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
        }
    }

    public void accept(UUID userId, Instant now) {
        requireOpen(now);
        status = InvitationStatus.ACCEPTED;
        acceptedBy = userId;
        acceptedAt = now;
    }

    public void revoke() {
        if (status != InvitationStatus.PENDING) {
            throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
        }
        status = InvitationStatus.REVOKED;
    }

    /** Frees the person's slot for a new invitation. */
    public void expire() {
        status = InvitationStatus.EXPIRED;
    }

    /** A new link (the old one stops working) and a new deadline. Returns the previous hash, to undo if sending fails. */
    public String renew(String newTokenHash, Instant newExpiry) {
        if (status != InvitationStatus.PENDING) {
            throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
        }
        String previous = tokenHash;
        tokenHash = newTokenHash;
        expiresAt = newExpiry;
        return previous;
    }

    /** Puts back the link and deadline replaced by {@link #renew}. */
    public void restore(String previousHash, Instant previousExpiry) {
        tokenHash = previousHash;
        expiresAt = previousExpiry;
    }
}
