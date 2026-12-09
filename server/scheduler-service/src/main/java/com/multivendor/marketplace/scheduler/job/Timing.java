package com.multivendor.marketplace.scheduler.job;

import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

/** A marketplace's time zone and the schedule a job follows there. */
@Component
public class Timing {

    private static final Logger log = LoggerFactory.getLogger(Timing.class);
    private static final ZoneId DEFAULT_ZONE = ZoneId.of(Setting.TIME_ZONE.defaultValue());

    private final TenantEntitlements entitlements;

    public Timing(TenantEntitlements entitlements) {
        this.entitlements = entitlements;
    }

    /** The marketplace's TIME_ZONE; the default if tenant-service cannot say (a cron is then at most hours off, never skipped). */
    public ZoneId zone(UUID tenantId) {
        try {
            return entitlements.of(tenantId).zone();
        } catch (RuntimeException ex) {
            log.warn("Time zone of marketplace {} unknown; using {}", tenantId, DEFAULT_ZONE);
            return DEFAULT_ZONE;
        }
    }

    /** The super-admin's schedule for this marketplace, or the job's default. */
    public static Schedule effective(Integer everySeconds, String cron, Schedule fallback) {
        if (everySeconds != null) {
            return new Schedule(Duration.ofSeconds(everySeconds), null);
        }
        if (cron != null) {
            return new Schedule(null, cron);
        }
        return fallback;
    }

    /**
     * The first run of a job newly scheduled for a marketplace. Interval jobs start at a stable offset within
     * their interval (at most a minute), so a hundred marketplaces do not all run in the same second.
     */
    public Instant first(UUID tenantId, String jobKey, Schedule schedule, Instant now) {
        if (schedule.every() == null) {
            return schedule.next(now, zone(tenantId));
        }
        long window = Math.max(1, Math.min(schedule.every().toMillis(), 60_000));
        long offset = Math.floorMod((tenantId.toString() + jobKey).hashCode(), window);
        return now.plusMillis(offset);
    }
}
