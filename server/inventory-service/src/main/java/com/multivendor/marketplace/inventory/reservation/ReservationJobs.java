package com.multivendor.marketplace.inventory.reservation;

import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.EnumSet;
import java.util.Set;

/**
 * inventory.expire-holds: gives held stock back to sale once an unpaid order's hold runs out. Runs for each
 * marketplace on scheduler-service's schedule, also while it is suspended, so stock is never stuck.
 */
@Component
public class ReservationJobs implements TenantJob {

    private final ReservationService reservations;
    private final Clock clock;

    public ReservationJobs(ReservationService reservations, Clock clock) {
        this.reservations = reservations;
        this.clock = clock;
    }

    @Override
    public String key() {
        return "inventory.expire-holds";
    }

    @Override
    public String description() {
        return "Releases stock held for unpaid orders once the hold expires.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);
    }

    @Override
    public JobResult run(JobRun run) {
        int total = 0;
        int n;
        do {
            n = reservations.expireBatch();
            total += n;
        } while (n == ReservationService.EXPIRY_BATCH_SIZE && total < run.maxItems() && run.hasTime(clock));
        return JobResult.done(total, n == ReservationService.EXPIRY_BATCH_SIZE);
    }
}
