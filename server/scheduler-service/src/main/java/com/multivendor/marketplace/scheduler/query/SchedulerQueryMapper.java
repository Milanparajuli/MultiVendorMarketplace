package com.multivendor.marketplace.scheduler.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only queries returning flat records. SQL in {@code resources/mapper/SchedulerQueryMapper.xml}. */
@Mapper
public interface SchedulerQueryMapper {

    /** Newest first, keyset on (started_at, id). Every filter is optional. */
    List<RunRow> runs(@Param("tenantId") UUID tenantId, @Param("jobKey") String jobKey, @Param("status") String status,
                      @Param("beforeAt") Instant beforeAt, @Param("beforeId") UUID beforeId, @Param("limit") int limit);

    record RunRow(UUID id, UUID tenantId, String slug, String jobKey, String service, String trigger, String status, Integer processed,
                  Boolean more, String note, Instant startedAt, Instant finishedAt, Long millis) {
    }
}
