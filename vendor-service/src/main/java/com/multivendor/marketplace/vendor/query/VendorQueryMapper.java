package com.multivendor.marketplace.vendor.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only vendor queries. SQL in {@code resources/mapper/VendorQueryMapper.xml}. */
@Mapper
public interface VendorQueryMapper {

    List<VendorRows.VendorSummaryRow> searchVendors(@Param("pattern") String pattern, @Param("status") VendorStatus status,
                                                   @Param("page") QueryPage page);

    long countVendors(@Param("pattern") String pattern, @Param("status") VendorStatus status);

    /** Active stores, newest first, starting after the given position; fetch {@code limit} rows. */
    List<VendorRows.StoreRow> listStores(@Param("pattern") String pattern, @Param("afterAt") Instant afterAt,
                                         @Param("afterId") UUID afterId, @Param("limit") int limit);

    List<VendorRows.MembershipRow> findMemberships(@Param("userId") UUID userId);
}
