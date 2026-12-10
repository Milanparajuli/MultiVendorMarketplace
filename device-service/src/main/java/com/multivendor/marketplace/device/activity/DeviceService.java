package com.multivendor.marketplace.device.activity;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.device.client.AuthSessionsClient;
import com.multivendor.marketplace.device.query.DeviceQueryService;
import com.multivendor.marketplace.device.query.DeviceRows.DeviceRow;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/** What users do with their own devices. Everything is scoped to the signed-in user. */
@Service
public class DeviceService {

    private final DeviceQueryService queries;
    private final ActivityRecorder recorder;
    private final AuthSessionsClient auth;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public DeviceService(DeviceQueryService queries, ActivityRecorder recorder, AuthSessionsClient auth, JdbcClient jdbc,
                         AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager) {
        this.queries = queries;
        this.recorder = recorder;
        this.auth = auth;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Ends every session on the device. auth-service is called first (no database transaction is open during the
     * call); only when it confirms is the device marked signed out here, so the list never claims a device is
     * signed out while its sessions still work.
     */
    public DeviceRow signOut(UUID deviceRowId) {
        UUID userId = CurrentUser.require().id();
        DeviceRow device = queries.device(userId, deviceRowId);
        int ended = InternalResponses.data(auth.signOutDevice(userId, device.deviceId())).getOrDefault("sessionsEnded", 0);
        tx.executeWithoutResult(status -> {
            recorder.markSignedOut(userId, device.deviceId(), Timestamp.from(clock.instant()));
            audit.record("DEVICE_SIGNED_OUT", "DEVICE", deviceRowId, Map.of("sessionsEnded", ended));
        });
        return queries.device(userId, deviceRowId);
    }

    /** Registers the device's notification token; a signed-out device cannot receive one. */
    public DeviceRow registerPushToken(UUID deviceRowId, String token) {
        UUID userId = CurrentUser.require().id();
        DeviceRow device = queries.device(userId, deviceRowId);
        if (!device.signedIn()) {
            throw com.multivendor.marketplace.shared.kernel.error.BusinessException.invalidField("deviceId", "SignedOut",
                    "is signed out; sign in on the device first");
        }
        tx.executeWithoutResult(status -> jdbc.sql("""
                        update devices set push_token = :token, push_token_at = :now, updated_at = :now, version = version + 1
                        where id = :id and user_id = :userId
                        """)
                .param("token", token).param("now", Timestamp.from(clock.instant())).param("id", deviceRowId).param("userId", userId)
                .update());
        return queries.device(userId, deviceRowId);
    }

    /** The signed-in user's device with this X-Device-Id; it exists once the device has signed in. */
    public UUID currentDevice(String deviceId) {
        UUID userId = CurrentUser.require().id();
        return jdbc.sql("select id from devices where user_id = :userId and device_id = :deviceId")
                .param("userId", userId).param("deviceId", deviceId).query(UUID.class).optional()
                .orElseThrow(() -> new com.multivendor.marketplace.shared.kernel.error.BusinessException(
                        com.multivendor.marketplace.device.DeviceErrorCode.DEVICE_NOT_FOUND));
    }

    public DeviceRow removePushToken(UUID deviceRowId) {
        UUID userId = CurrentUser.require().id();
        queries.device(userId, deviceRowId);
        tx.executeWithoutResult(status -> jdbc.sql("""
                        update devices set push_token = null, push_token_at = null, updated_at = :now, version = version + 1
                        where id = :id and user_id = :userId
                        """)
                .param("now", Timestamp.from(clock.instant())).param("id", deviceRowId).param("userId", userId)
                .update());
        return queries.device(userId, deviceRowId);
    }
}
