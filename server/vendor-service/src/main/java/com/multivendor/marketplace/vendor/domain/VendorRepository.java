package com.multivendor.marketplace.vendor.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface VendorRepository extends JpaRepository<Vendor, UUID> {

    boolean existsByOwnerUserIdAndStatusIn(UUID ownerUserId, Collection<VendorStatus> statuses);

    boolean existsBySlug(String slug);

    Optional<Vendor> findBySlugAndStatus(String slug, VendorStatus status);

    @Query("""
            select v from Vendor v
            where (:status is null or v.status = :status)
              and (:query is null or lower(v.businessName) like lower(concat('%', cast(:query as string), '%'))
                                  or lower(v.contactEmail) like lower(concat('%', cast(:query as string), '%'))
                                  or v.registrationNumber = :query)
            """)
    Page<Vendor> search(@Param("query") String query, @Param("status") VendorStatus status, Pageable pageable);

    @Query("""
            select v from Vendor v
            where v.status = com.multivendor.marketplace.vendor.domain.VendorStatus.ACTIVE
              and (:query is null or lower(v.displayName) like lower(concat('%', cast(:query as string), '%')))
            """)
    Page<Vendor> searchActive(@Param("query") String query, Pageable pageable);
}
