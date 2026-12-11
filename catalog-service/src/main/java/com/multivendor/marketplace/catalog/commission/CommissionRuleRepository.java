package com.multivendor.marketplace.catalog.commission;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CommissionRuleRepository extends JpaRepository<CommissionRule, UUID> {

    /** Another rule for exactly the same store and category whose period meets [from, until); until null = open-ended. */
    @Query(value = """
            select exists (select 1 from commission_rules r
            where r.deleted_at is null and r.vendor_id is not distinct from :vendorId and r.category_id is not distinct from :categoryId
              and (cast(:until as timestamptz) is null or r.starts_at < cast(:until as timestamptz))
              and (r.ends_at is null or r.ends_at > :from))
            """, nativeQuery = true)
    boolean overlaps(@Param("vendorId") UUID vendorId, @Param("categoryId") UUID categoryId,
                     @Param("from") Instant from, @Param("until") Instant until);
}
