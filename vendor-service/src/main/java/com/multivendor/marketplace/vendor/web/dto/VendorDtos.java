package com.multivendor.marketplace.vendor.web.dto;

import com.multivendor.marketplace.vendor.application.ReviewDecision;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.domain.VendorStatusChange;
import com.multivendor.marketplace.vendor.member.MemberRole;
import com.multivendor.marketplace.vendor.member.VendorMember;
import com.multivendor.marketplace.vendor.member.VendorPermission;
import com.multivendor.marketplace.vendor.member.VendorRole;
import com.multivendor.marketplace.vendor.member.RoleService;
import com.multivendor.marketplace.vendor.invitation.InvitationService;
import com.multivendor.marketplace.vendor.invitation.InvitationStatus;
import com.multivendor.marketplace.vendor.invitation.VendorInvitation;
import com.multivendor.marketplace.vendor.payout.PayoutAccount;
import com.multivendor.marketplace.vendor.payout.PayoutAccountStatus;
import com.multivendor.marketplace.vendor.payout.PayoutMethod;
import com.multivendor.marketplace.vendor.query.VendorRows;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Request and response bodies of the vendor API. */
public final class VendorDtos {

    static final String PHONE = "^\\+?[1-9][0-9]{6,14}$";
    static final String TEXT = "^[^\\p{Cntrl}]+$";
    /** Multi-line text: control characters other than line breaks and tabs are rejected. */
    static final String MULTILINE = "^[^\\p{Cntrl}]*(?:[\\r\\n\\t]+[^\\p{Cntrl}]*)*$";
    static final String CATEGORY = "^[A-Z0-9_]{2,60}$";
    static final String LOGO_URL = "(^https://[^\\s]{4,490}$)|(^/api/gw/files/[0-9a-f-]{36}/stores/[0-9a-f-]{36}\\.(png|jpg|webp)$)";
    static final String HTTPS_URL = "^https://[^\\s]{4,490}$";

    private VendorDtos() {
    }

    // ---- requests --------------------------------------------------------------------------------------

    public record ApplicationRequest(
            @NotBlank @Size(max = 150) @Pattern(regexp = TEXT) String businessName,
            @NotBlank @Size(max = 120) @Pattern(regexp = TEXT) String ownerName,
            @NotBlank @Email @Size(max = 254) String contactEmail,
            @NotBlank @Pattern(regexp = PHONE, message = "must be a valid phone number, e.g. +9779812345678") String contactPhone,
            @NotBlank @Size(max = 500) @Pattern(regexp = MULTILINE) String businessAddress,
            @NotBlank @Size(max = 500) @Pattern(regexp = MULTILINE) String pickupAddress,
            @NotBlank @Size(max = 60) @Pattern(regexp = TEXT) String registrationNumber,
            @Size(max = 60) @Pattern(regexp = TEXT) String taxNumber,
            @NotEmpty @Size(max = 20) Set<@NotNull @Pattern(regexp = CATEGORY, message = "must be an upper-case category code") String> categories) {

        public Vendor.ApplicationDetails toDetails() {
            return new Vendor.ApplicationDetails(businessName.strip(), ownerName.strip(), contactEmail.strip().toLowerCase(),
                    contactPhone.strip(), businessAddress.strip(), pickupAddress.strip(), registrationNumber.strip(),
                    taxNumber == null || taxNumber.isBlank() ? null : taxNumber.strip(), categories);
        }
    }

    public record ApplyRequest(
            @NotNull @jakarta.validation.Valid ApplicationRequest application,
            @NotBlank @Size(max = 40) String agreementVersion,
            @AssertTrue(message = "must be accepted") boolean acceptAgreement) {
    }

    public record StoreProfileRequest(
            @NotBlank @Size(max = 150) @Pattern(regexp = TEXT) String displayName,
            @Pattern(regexp = LOGO_URL, message = "must be an uploaded picture or an https URL") String logoUrl,
            @Size(max = 4000) @Pattern(regexp = MULTILINE) String description,
            @Size(max = 4000) @Pattern(regexp = MULTILINE) String returnPolicy,
            @Email @Size(max = 254) String supportEmail,
            @Pattern(regexp = PHONE, message = "must be a valid phone number") String supportPhone) {

        public Vendor.StoreProfile toProfile() {
            return new Vendor.StoreProfile(displayName.strip(), blank(logoUrl), blank(description), blank(returnPolicy),
                    blank(supportEmail), blank(supportPhone));
        }

        private static String blank(String value) {
            return value == null || value.isBlank() ? null : value.strip();
        }
    }

    public record PayoutAccountRequest(
            @NotNull PayoutMethod method,
            @NotBlank @Size(max = 150) @Pattern(regexp = TEXT) String accountName,
            @NotBlank @Size(max = 30) String accountNumber,
            @Size(max = 150) @Pattern(regexp = TEXT) String bankName,
            @Size(max = 150) @Pattern(regexp = TEXT) String bankBranch) {
        @Override
        public String toString() {
            return "PayoutAccountRequest[method=" + method + ", accountNumber=***]";
        }
    }

    /** roleIds: the store's roles to give (optional); permissions: given directly, on top of the roles. */
    public record AddMemberRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @Size(max = 10) Set<@NotNull UUID> roleIds,
            @NotNull @Size(max = 20) Set<@NotNull VendorPermission> permissions) {

        public Set<UUID> roles() {
            return roleIds == null ? Set.of() : roleIds;
        }
    }

    /** Replaces a member's roles and direct permissions. Leaving out roleIds takes all their roles away. */
    public record PermissionsRequest(@Size(max = 10) Set<@NotNull UUID> roleIds,
                                     @NotNull @Size(max = 20) Set<@NotNull VendorPermission> permissions) {

        public Set<UUID> roles() {
            return roleIds == null ? Set.of() : roleIds;
        }
    }

    /** A store role: a name the team recognises and the permissions it gives. */
    public record RoleRequest(
            @NotBlank @Size(max = 60) @Pattern(regexp = "^[^<>\\p{Cntrl}]*$") String name,
            @Size(max = 300) @Pattern(regexp = "^[^<>\\p{Cntrl}]*$") String description,
            @NotNull @Size(min = 1, max = 20) Set<@NotNull VendorPermission> permissions) {

        public String cleanName() {
            return name.strip();
        }

        public String cleanDescription() {
            return description == null || description.isBlank() ? null : description.strip();
        }
    }

    public record InvitationRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @Size(max = 10) Set<@NotNull UUID> roleIds,
            @NotNull @Size(max = 20) Set<@NotNull VendorPermission> permissions) {

        public Set<UUID> roles() {
            return roleIds == null ? Set.of() : roleIds;
        }
    }

    /** The token from the invitation link (after #). Sent in the body so it stays out of URLs and access logs. */
    public record InvitationTokenRequest(@NotBlank @Pattern(regexp = "^[A-Za-z0-9_-]{43}$") String token) {
        @Override
        public String toString() {
            return "InvitationTokenRequest[token=***]";
        }
    }

    public record ReviewRequest(@NotNull ReviewDecision decision, @Size(max = 1000) String reason) {
    }

    public record ReasonRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    // ---- responses -------------------------------------------------------------------------------------

    /** Full vendor record, for the vendor's own team and for marketplace staff. */
    public record VendorResponse(UUID id, UUID ownerUserId, String businessName, String slug, String ownerName,
                                 String contactEmail, String contactPhone, String businessAddress, String pickupAddress,
                                 String registrationNumber, String taxNumber, Set<String> categories, VendorStatus status,
                                 String statusReason, Instant submittedAt, Instant reviewedAt, StoreResponse store,
                                 Instant createdAt, Instant updatedAt) {

        public static VendorResponse from(Vendor v) {
            return new VendorResponse(v.getId(), v.getOwnerUserId(), v.getBusinessName(), v.getSlug(), v.getOwnerName(),
                    v.getContactEmail(), v.getContactPhone(), v.getBusinessAddress(), v.getPickupAddress(),
                    v.getRegistrationNumber(), v.getTaxNumber(), v.getCategories(), v.getStatus(), v.getStatusReason(),
                    v.getSubmittedAt(), v.getReviewedAt(), StoreResponse.from(v), v.getCreatedAt(), v.getUpdatedAt());
        }
    }

    /** What the public sees about a store. No owner, contact or registration details. */
    public record StoreResponse(UUID id, String slug, String displayName, String logoUrl, String description,
                                String returnPolicy, String supportEmail, String supportPhone, Set<String> categories,
                                Instant memberSince) {

        public static StoreResponse from(Vendor v) {
            return new StoreResponse(v.getId(), v.getSlug(), v.getDisplayName(), v.getLogoUrl(), v.getDescription(),
                    v.getReturnPolicy(), v.getSupportEmail(), v.getSupportPhone(), v.getCategories(), v.getCreatedAt());
        }
    }

    public record StoreCardResponse(UUID id, String slug, String displayName, String logoUrl, String description,
                                    List<String> categories) {

        public static StoreCardResponse from(VendorRows.StoreRow row) {
            return new StoreCardResponse(row.id(), row.slug(), row.displayName(), row.logoUrl(), row.description(), row.categories());
        }
    }

    public record VendorSummaryResponse(UUID id, String businessName, String slug, String ownerName, String contactEmail,
                                        VendorStatus status, Instant submittedAt, Instant reviewedAt, Instant createdAt) {

        public static VendorSummaryResponse from(VendorRows.VendorSummaryRow r) {
            return new VendorSummaryResponse(r.id(), r.businessName(), r.slug(), r.ownerName(), r.contactEmail(), r.status(),
                    r.submittedAt(), r.reviewedAt(), r.createdAt());
        }
    }

    public record MembershipResponse(UUID vendorId, String businessName, String displayName, String slug,
                                     VendorStatus status, MemberRole role, List<String> permissions) {

        public static MembershipResponse from(VendorRows.MembershipRow r) {
            return new MembershipResponse(r.vendorId(), r.businessName(), r.displayName(), r.slug(), r.status(), r.role(),
                    r.permissions());
        }
    }

    public record StatusChangeResponse(VendorStatus fromStatus, VendorStatus toStatus, String reason, String actor,
                                       Instant occurredAt) {

        public static StatusChangeResponse from(VendorStatusChange c) {
            return new StatusChangeResponse(c.getFromStatus(), c.getToStatus(), c.getReason(), c.getActor(), c.getOccurredAt());
        }
    }

    /**
     * permissions: given directly; roles: the store roles held; effectivePermissions: what the member may actually do
     * (roles, direct permissions and what they imply; everything for the owner).
     */
    public record MemberResponse(UUID id, UUID vendorId, UUID userId, String email, MemberRole role, List<RoleRef> roles,
                                 List<VendorPermission> permissions, List<VendorPermission> effectivePermissions, Instant addedAt) {

        public static MemberResponse from(VendorMember m) {
            return new MemberResponse(m.getId(), m.getVendorId(), m.getUserId(), m.getUserEmail(), m.getRole(), RoleRef.of(m.getRoles()),
                    m.getPermissions().stream().sorted().toList(), m.effectivePermissions().stream().sorted().toList(), m.getCreatedAt());
        }
    }

    public record RoleRef(UUID id, String name) {
        static List<RoleRef> of(java.util.Collection<VendorRole> roles) {
            return roles.stream().map(r -> new RoleRef(r.getId(), r.getName()))
                    .sorted(java.util.Comparator.comparing(RoleRef::name, String.CASE_INSENSITIVE_ORDER)).toList();
        }
    }

    /** holders: active members and open invitations with the role; a role can only be deleted at 0. */
    public record RoleResponse(UUID id, String name, String description, List<VendorPermission> permissions,
                               List<VendorPermission> effectivePermissions, long holders, long version) {

        public static RoleResponse from(RoleService.RoleUse use) {
            VendorRole r = use.role();
            return new RoleResponse(r.getId(), r.getName(), r.getDescription(), r.getPermissions().stream().sorted().toList(),
                    VendorPermission.withImplied(r.getPermissions()).stream().sorted().toList(), use.holders(), r.getVersion());
        }
    }

    /** An invitation as the store sees it. status EXPIRED: past its date; send it again for a new link. */
    public record InvitationResponse(UUID id, String email, List<RoleRef> roles, List<VendorPermission> permissions,
                                     InvitationStatus status, Instant expiresAt, UUID invitedBy, Instant createdAt) {

        public static InvitationResponse from(VendorInvitation i, Instant now) {
            return new InvitationResponse(i.getId(), i.getEmail(), RoleRef.of(i.getRoles()), i.getPermissions().stream().sorted().toList(),
                    i.statusAt(now), i.getExpiresAt(), i.getInvitedBy(), i.getCreatedAt());
        }
    }

    /** What the invited person sees: the store, a masked email, and what they would be able to do. */
    public record InvitationPreviewResponse(String storeName, String email, List<String> roles, List<VendorPermission> permissions,
                                            InvitationStatus status, Instant expiresAt) {

        public static InvitationPreviewResponse from(InvitationService.Preview p) {
            return new InvitationPreviewResponse(p.storeName(), p.maskedEmail(), p.roles(), p.permissions().stream().sorted().toList(),
                    p.status(), p.expiresAt());
        }
    }

    /** Payout account with the number masked. */
    public record PayoutAccountResponse(UUID id, PayoutMethod method, String accountName, String accountNumber,
                                        String bankName, String bankBranch, PayoutAccountStatus status,
                                        Instant reviewedAt, String rejectionReason, Instant createdAt) {

        public static PayoutAccountResponse from(PayoutAccount a) {
            return new PayoutAccountResponse(a.getId(), a.getMethod(), a.getAccountName(), a.maskedAccountNumber(),
                    a.getBankName(), a.getBankBranch(), a.getStatus(), a.getReviewedAt(), a.getRejectionReason(), a.getCreatedAt());
        }
    }

    public record RevealedAccountResponse(UUID id, String accountNumber) {
        @Override
        public String toString() {
            return "RevealedAccountResponse[id=" + id + ", accountNumber=***]";
        }
    }

    /** Vendor facts other services need. */
    public record InternalVendorResponse(UUID id, String slug, String businessName, String displayName, VendorStatus status,
                                         boolean sellable, UUID ownerUserId, Set<String> categories) {

        public static InternalVendorResponse from(Vendor v) {
            return new InternalVendorResponse(v.getId(), v.getSlug(), v.getBusinessName(), v.getDisplayName(), v.getStatus(),
                    v.getStatus() == VendorStatus.ACTIVE, v.getOwnerUserId(), v.getCategories());
        }
    }

    public record InternalMembershipResponse(UUID vendorId, UUID userId, MemberRole role, List<VendorPermission> permissions) {

        public static InternalMembershipResponse from(VendorMember m) {
            // The effective set: other services check plain permission names and know nothing of roles.
            return new InternalMembershipResponse(m.getVendorId(), m.getUserId(), m.getRole(),
                    m.effectivePermissions().stream().sorted().toList());
        }
    }
}
