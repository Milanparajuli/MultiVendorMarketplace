package com.multivendor.marketplace.vendor.invitation;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VendorInvitationRepository extends JpaRepository<VendorInvitation, UUID> {

    @Query("select i from VendorInvitation i where i.tokenHash = :hash")
    Optional<VendorInvitation> findByToken(@Param("hash") String tokenHash);

    /** The invitation, locked: two accepts of the same link run one after the other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from VendorInvitation i where i.tokenHash = :hash")
    Optional<VendorInvitation> lockByToken(@Param("hash") String tokenHash);

    Optional<VendorInvitation> findByIdAndVendorId(UUID id, UUID vendorId);

    @Query("select i from VendorInvitation i where i.vendorId = :vendorId and i.status = 'PENDING' order by i.createdAt desc")
    List<VendorInvitation> findPending(@Param("vendorId") UUID vendorId);

    @Query("select i from VendorInvitation i where i.vendorId = :vendorId and lower(i.email) = lower(:email) and i.status = 'PENDING'")
    Optional<VendorInvitation> findPendingFor(@Param("vendorId") UUID vendorId, @Param("email") String email);
}
