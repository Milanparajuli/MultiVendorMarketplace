package com.multivendor.marketplace.device.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Push tokens for communication-service: where to send a user's notifications, and forgetting a token the push
 * provider no longer accepts. Not routed by the gateway. Scope {@code devices.push-tokens}.
 */
@Validated
@RestController
@RequestMapping("/internal/v1/devices/push-tokens")
@PreAuthorize("hasAuthority('SCOPE_devices.push-tokens')")
public class InternalPushTokenController {

    /** A device keeps at most one token; a user with more devices than this is unusual and gets the most recent. */
    private static final int MAX_DEVICES = 20;

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    public InternalPushTokenController(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    /** The push tokens of a user's signed-in devices, most recently active first. Scope devices.push-tokens. */
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<PushTarget>> forUser(@RequestParam UUID userId) {
        List<PushTarget> targets = jdbc.sql("""
                        select id, platform, push_token from devices
                        where user_id = :user and push_token is not null and signed_out_at is null
                        order by last_seen_at desc limit :n""")
                .param("user", userId).param("n", MAX_DEVICES)
                .query((rs, i) -> new PushTarget(rs.getObject("id", UUID.class), rs.getString("platform"), rs.getString("push_token")))
                .list();
        return ApiResponse.ok(targets, "Push tokens loaded.");
    }

    /** Forget a token the push provider reported as unregistered or invalid. Idempotent. Scope devices.push-tokens. */
    @PostMapping("/forget")
    @Transactional
    public ApiResponse<Void> forget(@Valid @RequestBody ForgetRequest body) {
        List<UUID> devices = jdbc.sql("""
                        update devices set push_token = null, push_token_at = null, updated_at = :now, version = version + 1
                        where push_token = :token returning id""")
                .param("token", body.token()).param("now", Timestamp.from(clock.instant()))
                .query(UUID.class).list();
        for (UUID device : devices) {
            audit.record("PUSH_TOKEN_REJECTED", "DEVICE", device, Map.of());
        }
        return ApiResponse.ok("Push token forgotten.");
    }

    public record PushTarget(UUID deviceId, String platform, String token) {
    }

    public record ForgetRequest(@NotBlank @Size(max = 512) String token) {
    }
}
