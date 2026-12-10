package com.multivendor.marketplace.vendor.member;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VendorMemberRepository extends JpaRepository<VendorMember, UUID> {

    Optional<VendorMember> findByVendorIdAndUserIdAndStatus(UUID vendorId, UUID userId, MemberStatus status);

    Optional<VendorMember> findByIdAndVendorId(UUID id, UUID vendorId);

    List<VendorMember> findByVendorIdAndStatusOrderByCreatedAtAsc(UUID vendorId, MemberStatus status);

    List<VendorMember> findByUserIdAndStatus(UUID userId, MemberStatus status);

    boolean existsByUserIdAndRoleAndStatus(UUID userId, MemberRole role, MemberStatus status);
}
