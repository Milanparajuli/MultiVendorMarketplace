package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.CommunicationErrorCode;
import com.multivendor.marketplace.communication.campaign.Campaigns;
import com.multivendor.marketplace.communication.query.CommunicationQueryMapper;
import com.multivendor.marketplace.communication.query.CommunicationQueryMapper.NotificationRow;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.Cursors;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in user's own notifications (the bell in the app). Any signed-in user; only their own are visible. */
@Validated
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final CommunicationQueryMapper queries;
    private final Campaigns campaigns;
    private final JdbcClient jdbc;
    private final Clock clock;

    public NotificationController(CommunicationQueryMapper queries, Campaigns campaigns, JdbcClient jdbc, Clock clock) {
        this.queries = queries;
        this.campaigns = campaigns;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Your notifications, newest first, cursor-paginated. {@code unreadOnly} keeps unread ones. Text is plain: show it as
     * text, never as HTML. {@code link} is a path in the web app to open on click. Live campaigns for you are added
     * here the first time you ask after they start.
     */
    @GetMapping
    @Transactional
    public ApiResponse<CursorPage<NotificationRow>> list(@RequestParam(defaultValue = "false") boolean unreadOnly,
                                                         @RequestParam(required = false) @Size(max = 200) String cursor,
                                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Cursors.Position after = Cursors.decode(cursor);
        campaigns.deliverTo(CurrentUser.require());
        List<NotificationRow> rows = queries.findNotifications(CurrentUser.require().id(), unreadOnly,
                after == null ? null : after.at(), after == null ? null : after.id(), size + 1);
        boolean more = rows.size() > size;
        List<NotificationRow> page = more ? rows.subList(0, size) : rows;
        return ApiResponse.ok(new CursorPage<>(List.copyOf(page),
                more ? Cursors.encode(page.getLast().createdAt(), page.getLast().id()) : null, more), "Notifications loaded.");
    }

    /** How many of your notifications are unread, for the badge on the bell. Apps poll this (every 30-60 seconds). */
    @GetMapping("/unread-count")
    @Transactional
    public ApiResponse<Map<String, Long>> unreadCount() {
        campaigns.deliverTo(CurrentUser.require());
        return ApiResponse.ok(Map.of("unread", queries.countUnread(CurrentUser.require().id())), "Unread count loaded.");
    }

    /** Mark one of your notifications read. Marking it again changes nothing. */
    @PostMapping("/{id}/read")
    @Transactional
    public ApiResponse<Void> read(@PathVariable UUID id) {
        UUID user = CurrentUser.require().id();
        int found = jdbc.sql("""
                        update notifications set read_at = coalesce(read_at, :now) where id = :id and user_id = :user""")
                .param("now", Timestamp.from(clock.instant())).param("id", id).param("user", user).update();
        if (found == 0) {
            throw new BusinessException(CommunicationErrorCode.NOTIFICATION_NOT_FOUND);
        }
        return ApiResponse.ok("Notification marked as read.");
    }

    /** Mark all your notifications read. */
    @PostMapping("/read-all")
    @Transactional
    public ApiResponse<Map<String, Integer>> readAll() {
        int marked = jdbc.sql("update notifications set read_at = :now where user_id = :user and read_at is null")
                .param("now", Timestamp.from(clock.instant())).param("user", CurrentUser.require().id()).update();
        return ApiResponse.ok(Map.of("marked", marked), "Notifications marked as read.");
    }
}
