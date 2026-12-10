package com.multivendor.marketplace.vendor.member;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VendorRoleRepository extends JpaRepository<VendorRole, UUID> {

    List<VendorRole> findByVendorIdOrderByNameAsc(UUID vendorId);

    Optional<VendorRole> findByIdAndVendorId(UUID id, UUID vendorId);

    List<VendorRole> findByVendorIdAndIdIn(UUID vendorId, Collection<UUID> ids);

    long countByVendorId(UUID vendorId);

    boolean existsByVendorIdAndNameIgnoreCase(UUID vendorId, String name);

    /** Active members and pending invitations that hold the role. */
    @Query(value = """
            select (select count(*) from vendor_member_roles mr join vendor_members m on m.id = mr.member_id
                    where mr.role_id = :roleId and m.status = 'ACTIVE')
                 + (select count(*) from vendor_invitation_roles ir join vendor_invitations i on i.id = ir.invitation_id
                    where ir.role_id = :roleId and i.status = 'PENDING')""", nativeQuery = true)
    long countHolders(@Param("roleId") UUID roleId);
}
