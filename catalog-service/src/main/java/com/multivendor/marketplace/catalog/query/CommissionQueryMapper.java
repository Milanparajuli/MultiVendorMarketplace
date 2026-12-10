package com.multivendor.marketplace.catalog.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Commission reads. SQL in {@code resources/mapper/CommissionQueryMapper.xml}. */
@Mapper
public interface CommissionQueryMapper {

    /** @param state ACTIVE, UPCOMING or ENDED; null for all */
    record RuleFilter(UUID vendorId, UUID categoryId, String state, Instant now) {
    }

    /**
     * @param state  ACTIVE, UPCOMING or ENDED at the time of the query
     * @param scope  STORE_CATEGORY, STORE, CATEGORY or MARKETPLACE
     */
    record RuleRow(UUID id, String scope, UUID vendorId, String vendorName, UUID categoryId, String categoryPath, int rateBps,
                   Instant startsAt, Instant endsAt, String state, String note, Instant createdAt) {
    }

    /**
     * What a store pays in one category now.
     *
     * @param source  the rule scope that decided it (STORE_CATEGORY, STORE, CATEGORY, MARKETPLACE) or CATEGORY_RATE
     * @param until   when that rule ends (null: until changed)
     */
    record StoreRateRow(UUID categoryId, String categoryPath, int rateBps, String source, UUID ruleId, Instant until) {
    }

    List<RuleRow> findRules(@Param("f") RuleFilter filter, @Param("page") QueryPage page);

    long countRules(@Param("f") RuleFilter filter);

    List<StoreRateRow> findStoreRates(@Param("vendorId") UUID vendorId, @Param("now") Instant now);
}
