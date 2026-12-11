package com.multivendor.marketplace.order.coupon;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {

    Optional<Coupon> findByCode(String code);

    boolean existsByCode(String code);

    /** Serialises redemptions of one coupon, so limits hold under concurrent checkouts. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Coupon c where c.id = :id")
    Optional<Coupon> lockById(@Param("id") UUID id);

    List<Coupon> findAllByOrderByCreatedAtDesc();

    /** Switched-on automatic offers within their dates; usage limits are checked by the caller. */
    @Query("select c from Coupon c where c.automatic and c.active and c.startsAt <= :now and c.endsAt > :now order by c.endsAt")
    List<Coupon> findAutomatic(@Param("now") java.time.Instant now);
}
