package com.multivendor.marketplace.scheduler.config;

import com.multivendor.marketplace.scheduler.job.Schedule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Map;

/**
 * The job catalogue and how the dispatcher behaves. Checked at start-up: a job with a missing service, two
 * schedules or a default faster than its own minimum stops the service from starting.
 *
 * @param tick                  how often due runs are looked for
 * @param claimBatch            most runs claimed per tick
 * @param perServiceConcurrency most calls in flight to one service at once
 * @param syncEvery             how often the list of marketplaces is fetched from tenant-service
 * @param keepRuns              how long run history is kept
 * @param services              base URL of each service that owns jobs
 * @param jobs                  every job, by key ({@code <service>.<what>})
 */
@Validated
@ConfigurationProperties("mvm.scheduler")
public record SchedulerProperties(
        @NotNull Duration tick,
        @Min(1) @Max(500) int claimBatch,
        @Min(1) @Max(64) int perServiceConcurrency,
        @NotNull Duration syncEvery,
        @NotNull Duration keepRuns,
        @NotEmpty Map<String, @NotBlank String> services,
        @NotEmpty Map<String, @Valid JobDefinition> jobs) {

    /**
     * @param every    default fixed interval (or cron, not both)
     * @param cron     default cron (Spring, 6 fields) in each marketplace's time zone
     * @param minEvery no marketplace's schedule may be faster
     * @param timeout  the longest one run may take; the service is told to stop a little earlier
     * @param maxItems most items one run handles; the rest goes to the next run
     */
    public record JobDefinition(@NotBlank String service, @NotBlank String description, Duration every, String cron,
                                @NotNull Duration minEvery, @NotNull Duration timeout, @Min(1) @Max(1_000_000) int maxItems) {

        public Schedule defaultSchedule() {
            return Schedule.of(every, cron);
        }
    }

    public SchedulerProperties {
        jobs.forEach((key, job) -> {
            if (!key.matches("^[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*$")) {
                throw new IllegalArgumentException("Job key " + key + " must look like service.what");
            }
            if (!services.containsKey(job.service())) {
                throw new IllegalArgumentException("Job " + key + " belongs to " + job.service() + ", which has no URL in mvm.scheduler.services");
            }
            if (job.timeout().compareTo(Duration.ofSeconds(10)) < 0 || job.timeout().compareTo(Duration.ofMinutes(10)) > 0) {
                throw new IllegalArgumentException("Job " + key + ": timeout must be between 10s and 10m");
            }
            Schedule schedule = job.defaultSchedule();
            String problem = schedule.problem(job.minEvery());
            if (problem != null) {
                throw new IllegalArgumentException("Job " + key + ": default schedule " + problem);
            }
        });
    }
}
