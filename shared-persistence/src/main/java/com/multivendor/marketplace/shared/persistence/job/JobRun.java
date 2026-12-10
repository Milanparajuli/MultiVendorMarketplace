package com.multivendor.marketplace.shared.persistence.job;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * One run of a job for the current marketplace.
 *
 * @param deadline stop starting new batches after this; the caller stops waiting a little later
 * @param maxItems at most this many items in this run; the rest is left for the next one ({@code more})
 */
public record JobRun(UUID runId, Trigger trigger, Instant deadline, int maxItems) {

    public enum Trigger {
        /** Due on the marketplace's schedule. */
        SCHEDULED,
        /** Started by the super-admin ("run now"). */
        MANUAL,
        /** Run by the service itself because scheduler-service stayed silent past the expected time. */
        FALLBACK
    }

    public boolean hasTime(Clock clock) {
        return clock.instant().isBefore(deadline);
    }
}
