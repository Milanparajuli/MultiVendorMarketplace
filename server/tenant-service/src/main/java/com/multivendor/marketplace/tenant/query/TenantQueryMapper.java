package com.multivendor.marketplace.tenant.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only queries. SQL in {@code resources/mapper/TenantQueryMapper.xml}. */
@Mapper
public interface TenantQueryMapper {

    List<TenantRow> search(@Param("f") Filter filter, @Param("page") QueryPage page);

    long count(@Param("f") Filter filter);

    /** @param q matches slug, name or contact email (case-insensitive, already escaped for LIKE) */
    record Filter(String status, String planCode, String q) {
    }

    record TenantRow(UUID id, String slug, String name, String contactEmail, String status, String planCode, String planName,
                     BigDecimal monthlyPrice, Instant createdAt, Instant activatedAt) {
    }
}
