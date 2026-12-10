package com.multivendor.marketplace.device.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Read-only queries. SQL in {@code resources/mapper/DeviceQueryMapper.xml}. */
@Mapper
public interface DeviceQueryMapper {

    List<DeviceRows.DeviceRow> findDevices(@Param("userId") UUID userId);

    DeviceRows.DeviceRow findDevice(@Param("userId") UUID userId, @Param("id") UUID id);

    List<DeviceRows.LoginEventRow> findLoginEvents(@Param("f") LoginEventFilter filter, @Param("afterAt") Instant afterAt,
                                                   @Param("afterId") UUID afterId, @Param("limit") int limit);

    /** All filters optional; {@code userId} is always set for a user's own history. */
    record LoginEventFilter(UUID userId, String eventType, String ipAddress, Instant from, Instant to) {
    }
}
