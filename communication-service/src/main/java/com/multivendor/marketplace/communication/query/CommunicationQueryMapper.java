package com.multivendor.marketplace.communication.query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** Read-only queries returning flat records. SQL in {@code resources/mapper/CommunicationQueryMapper.xml}. */
@Mapper
public interface CommunicationQueryMapper {

    List<NotificationRow> findNotifications(@Param("userId") UUID userId, @Param("unreadOnly") boolean unreadOnly,
                                            @Param("afterAt") Instant afterAt, @Param("afterId") UUID afterId, @Param("limit") int limit);

    long countUnread(@Param("userId") UUID userId);

    record NotificationRow(UUID id, String kind, String title, String body, String link, Instant createdAt, Instant readAt) {
    }
}
