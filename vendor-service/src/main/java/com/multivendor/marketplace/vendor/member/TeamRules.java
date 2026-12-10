package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Who may hand out what. The owner may give any permission except the owner-only ones. Staff with MANAGE_STAFF may
 * only give what they hold themselves, and only manage members who hold nothing more than they do, so delegating
 * the team never lets anyone raise their own or anyone else's access above theirs. Nobody changes their own access.
 */
public final class TeamRules {

    private TeamRules() {
    }

    /** May {@code actor} give these roles and direct permissions? */
    public static void requireGrantable(VendorMember actor, Collection<VendorRole> roles, Set<VendorPermission> permissions) {
        VendorMember.requireStaffPermissions(permissions);
        if (actor.isOwner()) {
            return;
        }
        Set<VendorPermission> wanted = EnumSet.noneOf(VendorPermission.class);
        wanted.addAll(permissions);
        roles.forEach(r -> wanted.addAll(r.getPermissions()));
        if (!actor.effectivePermissions().containsAll(VendorPermission.withImplied(wanted))) {
            throw new BusinessException(VendorErrorCode.PERMISSION_NOT_HELD);
        }
    }

    /** May {@code actor} change or remove {@code target}? */
    public static void requireManageable(VendorMember actor, VendorMember target) {
        if (target.isOwner()) {
            throw new BusinessException(VendorErrorCode.OWNER_MEMBERSHIP_LOCKED);
        }
        if (target.getId().equals(actor.getId())) {
            throw new BusinessException(VendorErrorCode.OWN_MEMBERSHIP_LOCKED);
        }
        if (!actor.isOwner() && !actor.effectivePermissions().containsAll(target.effectivePermissions())) {
            throw new BusinessException(VendorErrorCode.PERMISSION_NOT_HELD);
        }
    }
}
