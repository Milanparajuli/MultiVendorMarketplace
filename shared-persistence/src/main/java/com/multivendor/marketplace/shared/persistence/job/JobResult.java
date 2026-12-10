package com.multivendor.marketplace.shared.persistence.job;

/**
 * @param processed items handled in this run
 * @param more      work was left (item or time budget reached): run again soon
 * @param note      why it was skipped or failed, or a short summary; never personal data
 */
public record JobResult(Outcome outcome, int processed, boolean more, String note) {

    public enum Outcome {
        SUCCEEDED,
        /** Nothing it was allowed to do: paused, outside the plan, marketplace status, already running. Not a failure. */
        SKIPPED,
        FAILED
    }

    public static JobResult done(int processed, boolean more) {
        return new JobResult(Outcome.SUCCEEDED, processed, more, null);
    }

    public static JobResult skipped(String why) {
        return new JobResult(Outcome.SKIPPED, 0, false, why);
    }

    public static JobResult failed(String why) {
        return new JobResult(Outcome.FAILED, 0, false, why);
    }
}
