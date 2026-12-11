package com.multivendor.marketplace.device.activity;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.util.UUID;

/**
 * Turns auth-service's sign-in events into login history and the device list. Every statement is safe to repeat
 * and safe to receive out of order: history rows are keyed by the event id, and device times only move forward.
 */
@Component
public class ActivityRecorder {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public ActivityRecorder(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * The customer closed their account: their devices and push tokens go. Sign-in history is a security record
     * (append-only) and stays for its retention period, tied only to the now anonymous user id.
     */
    public void accountDeleted(EventEnvelope event) {
        java.util.UUID userId = java.util.UUID.fromString(event.payload().get("userId").asString());
        jdbc.sql("delete from devices where user_id = :u").param("u", userId).update();
    }

    public void signedIn(EventEnvelope event) {
        Activity a = read(event);
        history(event, "SIGNED_IN", a);
        if (a.userId() != null && a.deviceId() != null) {
            jdbc.sql("""
                            insert into devices (id, user_id, device_id, name, platform, app_version, user_agent, last_ip,
                                                 first_seen_at, last_seen_at, last_sign_in_at, created_at, updated_at)
                            values (:id, :userId, :deviceId, :name, :platform, :appVersion, :userAgent, :ip, :at, :at, :at, :at, :at)
                            on conflict (user_id, device_id) do update set
                                name = coalesce(excluded.name, devices.name),
                                platform = coalesce(excluded.platform, devices.platform),
                                app_version = case when excluded.last_seen_at >= devices.last_seen_at
                                                   then coalesce(excluded.app_version, devices.app_version) else devices.app_version end,
                                user_agent = case when excluded.last_seen_at >= devices.last_seen_at
                                                  then coalesce(excluded.user_agent, devices.user_agent) else devices.user_agent end,
                                last_ip = case when excluded.last_seen_at >= devices.last_seen_at
                                               then excluded.last_ip else devices.last_ip end,
                                first_seen_at = least(devices.first_seen_at, excluded.first_seen_at),
                                last_seen_at = greatest(devices.last_seen_at, excluded.last_seen_at),
                                last_sign_in_at = greatest(devices.last_sign_in_at, excluded.last_sign_in_at),
                                updated_at = excluded.updated_at,
                                version = devices.version + 1
                            """)
                    .param("id", UuidV7.generate()).param("userId", a.userId()).param("deviceId", a.deviceId())
                    .param("name", a.deviceName()).param("platform", a.platform()).param("appVersion", a.appVersion())
                    .param("userAgent", a.userAgent()).param("ip", a.ipAddress()).param("at", Timestamp.from(event.occurredAt()))
                    .update();
        }
    }

    /** Failed attempts never create a device: someone guessing passwords must not appear in the owner's list. */
    public void signInFailed(EventEnvelope event) {
        history(event, "SIGN_IN_FAILED", read(event));
    }

    /** Keeps "last active" current; no history row, refreshes are too frequent to be useful there. */
    public void sessionRefreshed(EventEnvelope event) {
        Activity a = read(event);
        if (a.userId() == null || a.deviceId() == null) {
            return;
        }
        jdbc.sql("""
                        update devices set last_seen_at = :at,
                               last_ip = coalesce(:ip, last_ip), app_version = coalesce(:appVersion, app_version),
                               updated_at = :at, version = version + 1
                        where user_id = :userId and device_id = :deviceId and last_seen_at < :at
                        """)
                .param("at", Timestamp.from(event.occurredAt())).param("ip", a.ipAddress()).param("appVersion", a.appVersion())
                .param("userId", a.userId()).param("deviceId", a.deviceId())
                .update();
    }

    public void signedOut(EventEnvelope event) {
        Activity a = read(event);
        history(event, "SIGNED_OUT", a);
        if (a.userId() != null && a.deviceId() != null) {
            markSignedOut(a.userId(), a.deviceId(), Timestamp.from(event.occurredAt()));
        }
    }

    /** The device stops receiving notifications as soon as it is signed out. */
    public void markSignedOut(UUID userId, String deviceId, Timestamp at) {
        jdbc.sql("""
                        update devices set signed_out_at = greatest(coalesce(signed_out_at, :at), :at), push_token = null,
                               push_token_at = null, updated_at = :at, version = version + 1
                        where user_id = :userId and device_id = :deviceId
                        """)
                .param("at", at).param("userId", userId).param("deviceId", deviceId)
                .update();
    }

    private void history(EventEnvelope event, String type, Activity a) {
        jdbc.sql("""
                        insert into login_events (id, user_id, event_type, method, reason, session_id, device_id, device_name,
                                                  platform, app_version, ip_address, user_agent, occurred_at)
                        values (:id, :userId, :type, :method, :reason, :sessionId, :deviceId, :deviceName, :platform, :appVersion,
                                :ip, :userAgent, :at)
                        on conflict (id) do nothing
                        """)
                .param("id", event.id()).param("userId", a.userId()).param("type", type).param("method", a.method())
                .param("reason", a.reason()).param("sessionId", a.sessionId()).param("deviceId", a.deviceId())
                .param("deviceName", a.deviceName()).param("platform", a.platform()).param("appVersion", a.appVersion())
                .param("ip", a.ipAddress()).param("userAgent", a.userAgent()).param("at", Timestamp.from(event.occurredAt()))
                .update();
    }

    private Activity read(EventEnvelope event) {
        return json.treeToValue(event.payload(), Activity.class);
    }

    /** Mirrors auth-service's SignInActivity. */
    record Activity(UUID userId, UUID sessionId, String method, String reason, String deviceId, String deviceName,
                    String platform, String appVersion, String ipAddress, String userAgent) {
    }
}
