package com.multivendor.marketplace.vendor.invitation;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.security.Role;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.client.AuthClient;
import com.multivendor.marketplace.vendor.client.InvitationMailApi;
import com.multivendor.marketplace.vendor.domain.Vendor;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.member.MemberService;
import com.multivendor.marketplace.vendor.member.MemberStatus;
import com.multivendor.marketplace.vendor.member.TeamRules;
import com.multivendor.marketplace.vendor.member.VendorAccess;
import com.multivendor.marketplace.vendor.member.VendorMember;
import com.multivendor.marketplace.vendor.member.VendorMemberRepository;
import com.multivendor.marketplace.vendor.member.VendorPermission;
import com.multivendor.marketplace.vendor.member.VendorRole;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Inviting people to a store's team by email, whether or not they have an account yet. The link carries a random
 * token; only its hash is stored. The person signs in (or registers) with the invited email and accepts; they then
 * join with the roles and permissions chosen, provided whoever invited them could still give those.
 */
@Service
public class InvitationService {

    public static final Duration VALID = Duration.ofDays(7);
    public static final int MAX_OPEN = 20;
    static final Duration RESEND_AFTER = Duration.ofMinutes(1);
    private static final Logger log = LoggerFactory.getLogger(InvitationService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final VendorInvitationRepository invitations;
    private final VendorMemberRepository members;
    private final VendorRepository vendors;
    private final MemberService team;
    private final VendorAccess access;
    private final AuthClient auth;
    private final InvitationMailApi mail;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public InvitationService(VendorInvitationRepository invitations, VendorMemberRepository members, VendorRepository vendors,
                             MemberService team, VendorAccess access, AuthClient auth, InvitationMailApi mail, AuditTrail audit,
                             Clock clock, PlatformTransactionManager transactionManager) {
        this.invitations = invitations;
        this.members = members;
        this.vendors = vendors;
        this.team = team;
        this.access = access;
        this.auth = auth;
        this.mail = mail;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** What the invited person sees before accepting. */
    public record Preview(String storeName, String maskedEmail, List<String> roles, Set<VendorPermission> permissions,
                          InvitationStatus status, Instant expiresAt) {
    }

    /** Invites someone (registered or not) and emails them the link. Needs MANAGE_STAFF. */
    public VendorInvitation invite(UUID vendorId, String email, Set<UUID> roleIds, Set<VendorPermission> permissions) {
        VendorMember.requireStaffPermissions(permissions);
        // Remote call before the transaction: is this person already on the team?
        Optional<AuthClient.AuthUser> account = auth.findByEmail(email);
        String token = newToken();
        record Created(VendorInvitation invitation, String storeName) {
        }
        Created created;
        try {
            created = tx.execute(status -> {
                VendorMember actor = team.requireActiveVendorForStaffChange(vendorId);
                Set<VendorRole> given = team.roles(vendorId, roleIds);
                TeamRules.requireGrantable(actor, given, permissions);
                account.ifPresent(u -> team.requireNotAlreadyMember(vendorId, u.id()));
                Instant now = clock.instant();
                Optional<VendorInvitation> open = invitations.findPendingFor(vendorId, email);
                if (open.isPresent()) {
                    if (open.get().statusAt(now) == InvitationStatus.PENDING) {
                        throw new BusinessException(VendorErrorCode.INVITATION_ALREADY_PENDING);
                    }
                    open.get().expire();
                    invitations.flush();
                }
                if (invitations.findPending(vendorId).stream().filter(i -> i.statusAt(now) == InvitationStatus.PENDING).count() >= MAX_OPEN) {
                    throw new BusinessException(VendorErrorCode.INVITATION_LIMIT_REACHED);
                }
                VendorInvitation invitation = invitations.saveAndFlush(new VendorInvitation(vendorId, email, hash(token),
                        now.plus(VALID), actor.getUserId(), given, permissions));
                audit.record("VENDOR_STAFF_INVITED", "VENDOR", vendorId, Map.of("invitationId", invitation.getId().toString(),
                        "roles", roleIds.toString(), "permissions", permissions.toString()));
                return new Created(invitation, storeName(vendorId));
            });
        } catch (DataIntegrityViolationException race) {
            // The same person invited twice at once: the unique index lets one through.
            throw new BusinessException(VendorErrorCode.INVITATION_ALREADY_PENDING);
        }
        VendorInvitation invitation = created.invitation();
        try {
            send(invitation, created.storeName(), token);
        } catch (RuntimeException ex) {
            // No email, no invitation: the person could never use it. The owner can simply try again.
            tx.executeWithoutResult(status -> invitations.deleteById(invitation.getId()));
            throw ex;
        }
        return invitation;
    }

    /** A new link and seven more days; the old link stops working. Needs MANAGE_STAFF. */
    public VendorInvitation resend(UUID vendorId, UUID invitationId) {
        String token = newToken();
        record Renewed(VendorInvitation invitation, String previousHash, Instant previousExpiry, String storeName) {
        }
        Renewed renewed = tx.execute(status -> {
            VendorInvitation invitation = manageable(team.requireActiveVendorForStaffChange(vendorId), vendorId, invitationId);
            if (invitation.getStatus() != InvitationStatus.PENDING) {
                throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
            }
            Instant now = clock.instant();
            // Each send sets the deadline VALID ahead, so this is when it was last sent: no email bombing.
            if (invitation.getExpiresAt().minus(VALID).isAfter(now.minus(RESEND_AFTER))) {
                throw new BusinessException(VendorErrorCode.INVITATION_RECENTLY_SENT);
            }
            Instant previousExpiry = invitation.getExpiresAt();
            String previous = invitation.renew(hash(token), now.plus(VALID));
            invitations.flush();
            audit.record("VENDOR_STAFF_INVITATION_RESENT", "VENDOR", vendorId, Map.of("invitationId", invitationId.toString()));
            return new Renewed(invitation, previous, previousExpiry, storeName(vendorId));
        });
        try {
            send(renewed.invitation(), renewed.storeName(), token);
        } catch (RuntimeException ex) {
            // The email did not go: keep the link the person already has.
            tx.executeWithoutResult(status -> invitations.findById(invitationId)
                    .ifPresent(i -> i.restore(renewed.previousHash(), renewed.previousExpiry())));
            throw ex;
        }
        return renewed.invitation();
    }

    /** Withdraws an invitation; its link stops working. Needs MANAGE_STAFF. */
    public void revoke(UUID vendorId, UUID invitationId) {
        tx.executeWithoutResult(status -> {
            VendorInvitation invitation = manageable(access.require(vendorId, VendorPermission.MANAGE_STAFF), vendorId, invitationId);
            invitation.revoke();
            audit.record("VENDOR_STAFF_INVITATION_REVOKED", "VENDOR", vendorId, Map.of("invitationId", invitationId.toString()));
        });
    }

    /** Open invitations (including ones past their date, shown as expired). Needs MANAGE_STAFF. */
    public List<VendorInvitation> open(UUID vendorId) {
        return tx.execute(status -> {
            access.require(vendorId, VendorPermission.MANAGE_STAFF);
            return invitations.findPending(vendorId);
        });
    }

    /** The invitation behind a link, for the page that offers to accept it. No sign-in needed; reveals little. */
    public Preview preview(String token) {
        return tx.execute(status -> {
            VendorInvitation invitation = invitations.findByToken(hash(token))
                    .orElseThrow(() -> new BusinessException(VendorErrorCode.INVITATION_NOT_FOUND));
            Set<VendorPermission> granted = new java.util.HashSet<>(invitation.getPermissions());
            invitation.getRoles().forEach(r -> granted.addAll(r.getPermissions()));
            return new Preview(storeName(invitation.getVendorId()), mask(invitation.getEmail()),
                    invitation.getRoles().stream().map(VendorRole::getName).sorted().toList(),
                    VendorPermission.withImplied(granted), invitation.statusAt(clock.instant()), invitation.getExpiresAt());
        });
    }

    /**
     * Joins the store as the signed-in user. Accepting the same link again returns the same membership, and two
     * accepts at once join once (the invitation row is locked).
     */
    public VendorMember accept(String token) {
        UUID userId = CurrentUser.require().id();
        String hash = hash(token);
        VendorInvitation seen = tx.execute(status -> invitations.findByToken(hash)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.INVITATION_NOT_FOUND)));
        Optional<VendorMember> done = acceptedBy(seen, userId);
        if (done.isPresent()) {
            return done.get();
        }
        seen.requireOpen(clock.instant());
        AuthClient.AuthUser user = auth.getUser(userId);
        if (!user.isActive()) {
            throw new BusinessException(VendorErrorCode.STAFF_USER_NOT_ELIGIBLE);
        }
        if (!user.email().equalsIgnoreCase(seen.getEmail())) {
            throw new BusinessException(VendorErrorCode.INVITATION_EMAIL_MISMATCH);
        }
        // Same order as adding staff: the role first, so a member never lacks it; a stray role grants nothing alone.
        auth.grantRole(userId, Role.VENDOR_STAFF);
        return tx.execute(status -> {
            VendorInvitation invitation = invitations.lockByToken(hash)
                    .orElseThrow(() -> new BusinessException(VendorErrorCode.INVITATION_NOT_FOUND));
            Optional<VendorMember> already = acceptedBy(invitation, userId);
            if (already.isPresent()) {
                return already.get();
            }
            Instant now = clock.instant();
            invitation.requireOpen(now);
            UUID vendorId = invitation.getVendorId();
            Vendor vendor = vendors.findById(vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
            if (vendor.getStatus() != VendorStatus.ACTIVE) {
                throw new BusinessException(VendorErrorCode.VENDOR_NOT_ACTIVE);
            }
            requireInviterStillMay(invitation);
            team.requireNotAlreadyMember(vendorId, userId);
            VendorMember member = members.save(VendorMember.staff(vendorId, userId, user.email(), invitation.getRoles(),
                    invitation.getPermissions(), invitation.getInvitedBy().toString()));
            invitation.accept(userId, now);
            audit.record("VENDOR_STAFF_JOINED", "VENDOR", vendorId, Map.of("invitationId", invitation.getId().toString(),
                    "memberId", member.getId().toString(), "userId", userId.toString()));
            return member;
        });
    }

    private Optional<VendorMember> acceptedBy(VendorInvitation invitation, UUID userId) {
        if (invitation.getStatus() != InvitationStatus.ACCEPTED || !userId.equals(invitation.getAcceptedBy())) {
            return Optional.empty();
        }
        Optional<VendorMember> member = tx.execute(status ->
                members.findByVendorIdAndUserIdAndStatus(invitation.getVendorId(), userId, MemberStatus.ACTIVE));
        if (member.isEmpty()) {
            // Joined, then removed from the team: the link does not bring them back.
            throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
        }
        return member;
    }

    /** Someone removed from the team, or no longer holding these permissions, cannot still hand them out. */
    private void requireInviterStillMay(VendorInvitation invitation) {
        VendorMember inviter = members.findByVendorIdAndUserIdAndStatus(invitation.getVendorId(), invitation.getInvitedBy(), MemberStatus.ACTIVE)
                .filter(m -> m.has(VendorPermission.MANAGE_STAFF))
                .orElseThrow(() -> new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING));
        try {
            TeamRules.requireGrantable(inviter, invitation.getRoles(), invitation.getPermissions());
        } catch (BusinessException ex) {
            throw new BusinessException(VendorErrorCode.INVITATION_NOT_PENDING);
        }
    }

    private VendorInvitation manageable(VendorMember actor, UUID vendorId, UUID invitationId) {
        VendorInvitation invitation = invitations.findByIdAndVendorId(invitationId, vendorId)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.INVITATION_NOT_FOUND));
        TeamRules.requireGrantable(actor, invitation.getRoles(), invitation.getPermissions());
        return invitation;
    }

    private void send(VendorInvitation invitation, String storeName, String token) {
        try {
            mail.storeTeam(new InvitationMailApi.StoreTeamInvitation(invitation.getEmail(), storeName, token, invitation.getExpiresAt()));
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Could not email store invitation {}: {}", invitation.getId(), ex.getMessage());
            throw new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    private String storeName(UUID vendorId) {
        return vendors.findById(vendorId).map(Vendor::getDisplayName).orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** a***@example.com: enough to recognise, not enough to harvest. */
    static String mask(String email) {
        int at = email.indexOf('@');
        return at <= 1 ? "*" + email.substring(Math.max(at, 0)) : email.charAt(0) + "***" + email.substring(at);
    }
}
