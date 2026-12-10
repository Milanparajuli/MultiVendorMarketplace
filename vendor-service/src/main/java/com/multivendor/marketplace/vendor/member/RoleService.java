package com.multivendor.marketplace.vendor.member;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A store's roles: named sets of permissions for its team. Managed by members with MANAGE_STAFF, within what they
 * hold themselves (see {@link TeamRules}).
 */
@Service
public class RoleService {

    private final VendorRoleRepository roles;
    private final VendorAccess access;
    private final AuditTrail audit;
    private final TransactionTemplate tx;

    public RoleService(VendorRoleRepository roles, VendorAccess access, AuditTrail audit, PlatformTransactionManager transactionManager) {
        this.roles = roles;
        this.access = access;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /** A role and how many members and open invitations hold it. */
    public record RoleUse(VendorRole role, long holders) {
    }

    public List<RoleUse> list(UUID vendorId) {
        return tx.execute(status -> {
            access.require(vendorId, VendorPermission.MANAGE_STAFF);
            return roles.findByVendorIdOrderByNameAsc(vendorId).stream().map(r -> new RoleUse(r, roles.countHolders(r.getId()))).toList();
        });
    }

    public RoleUse create(UUID vendorId, String name, String description, Set<VendorPermission> permissions) {
        return saving(() -> {
            VendorMember actor = access.require(vendorId, VendorPermission.MANAGE_STAFF);
            TeamRules.requireGrantable(actor, Set.of(), permissions);
            if (roles.countByVendorId(vendorId) >= VendorRole.MAX_PER_VENDOR) {
                throw new BusinessException(VendorErrorCode.ROLE_LIMIT_REACHED);
            }
            requireFreeName(vendorId, name);
            VendorRole role = roles.saveAndFlush(new VendorRole(vendorId, name, description, permissions, CurrentUser.require().id()));
            audit.record("VENDOR_ROLE_CREATED", "VENDOR", vendorId, Map.of("roleId", role.getId().toString(), "name", name,
                    "permissions", permissions.toString()));
            return new RoleUse(role, 0);
        });
    }

    /** Renames a role or changes its permissions; everyone holding it gets the new set on their next request. */
    public RoleUse update(UUID vendorId, UUID roleId, String name, String description, Set<VendorPermission> permissions) {
        return saving(() -> {
            VendorMember actor = access.require(vendorId, VendorPermission.MANAGE_STAFF);
            VendorRole role = find(vendorId, roleId);
            // Both what it gave and what it will give must be within the actor's own permissions.
            TeamRules.requireGrantable(actor, Set.of(role), permissions);
            if (!role.getName().equalsIgnoreCase(name)) {
                requireFreeName(vendorId, name);
            }
            role.change(name, description, permissions);
            roles.flush();
            audit.record("VENDOR_ROLE_CHANGED", "VENDOR", vendorId, Map.of("roleId", roleId.toString(), "name", name,
                    "permissions", permissions.toString()));
            return new RoleUse(role, roles.countHolders(roleId));
        });
    }

    /** Deletes a role nobody holds. */
    public void delete(UUID vendorId, UUID roleId) {
        try {
            deleteUnused(vendorId, roleId);
        } catch (DataIntegrityViolationException race) {
            // Given to someone between the check and the delete.
            throw new BusinessException(VendorErrorCode.ROLE_IN_USE);
        }
    }

    private void deleteUnused(UUID vendorId, UUID roleId) {
        tx.executeWithoutResult(status -> {
            VendorMember actor = access.require(vendorId, VendorPermission.MANAGE_STAFF);
            VendorRole role = find(vendorId, roleId);
            TeamRules.requireGrantable(actor, Set.of(role), Set.of());
            if (roles.countHolders(roleId) > 0) {
                throw new BusinessException(VendorErrorCode.ROLE_IN_USE);
            }
            roles.delete(role);
            roles.flush();
            audit.record("VENDOR_ROLE_DELETED", "VENDOR", vendorId, Map.of("roleId", roleId.toString(), "name", role.getName()));
        });
    }

    private VendorRole find(UUID vendorId, UUID roleId) {
        return roles.findByIdAndVendorId(roleId, vendorId).orElseThrow(() -> new BusinessException(VendorErrorCode.ROLE_NOT_FOUND));
    }

    private void requireFreeName(UUID vendorId, String name) {
        if (roles.existsByVendorIdAndNameIgnoreCase(vendorId, name)) {
            throw new BusinessException(VendorErrorCode.ROLE_NAME_TAKEN);
        }
    }

    /**
     * Runs a change in a transaction. Two requests taking the same name at once: the unique index stops the second.
     */
    private RoleUse saving(java.util.function.Supplier<RoleUse> change) {
        try {
            return tx.execute(status -> change.get());
        } catch (DataIntegrityViolationException race) {
            throw new BusinessException(VendorErrorCode.ROLE_NAME_TAKEN);
        }
    }
}
