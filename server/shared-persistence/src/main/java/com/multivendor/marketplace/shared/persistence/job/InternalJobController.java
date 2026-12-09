package com.multivendor.marketplace.shared.persistence.job;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * scheduler-service's way into this service's jobs, for the marketplace in X-Tenant-Id. Needs scope
 * {@code jobs.run}. Always answers 200 with the outcome, so a skipped or failed run is recorded, not retried as
 * if the call had failed.
 */
@RestController
@PreAuthorize("hasAuthority('SCOPE_jobs.run')")
public class InternalJobController {

    private final JobExecutor executor;
    private final Clock clock;

    public InternalJobController(JobExecutor executor, Clock clock) {
        this.executor = executor;
        this.clock = clock;
    }

    public record RunRequest(@NotNull UUID runId, @NotNull JobRun.Trigger trigger, @Min(1) @Max(600) int maxSeconds,
                             @Min(1) @Max(10_000) int maxItems, Instant nextExpectedAt) {
    }

    public record PauseRequest(boolean paused, @Size(max = 300) String reason) {
    }

    public record JobInfo(String key, String description, List<String> runsWhen, String requires) {
    }

    @GetMapping("/internal/v1/jobs")
    public ApiResponse<List<JobInfo>> list() {
        return ApiResponse.ok(executor.jobs().stream().sorted(Comparator.comparing(TenantJob::key))
                .map(j -> new JobInfo(j.key(), j.description(), j.runsWhen().stream().map(Enum::name).sorted().toList(),
                        j.requires() == null ? null : j.requires().name())).toList(), "Jobs loaded.");
    }

    @PostMapping("/internal/v1/jobs/{key}/runs")
    public ApiResponse<JobResult> run(@PathVariable String key, @Valid @RequestBody RunRequest body) {
        JobResult result = executor.execute(key, new JobRun(body.runId(), body.trigger(), clock.instant().plusSeconds(body.maxSeconds()),
                body.maxItems()), body.nextExpectedAt());
        return ApiResponse.ok(result, "Job " + result.outcome().name().toLowerCase(java.util.Locale.ROOT) + ".");
    }

    @PutMapping("/internal/v1/jobs/{key}/pause")
    public ApiResponse<Void> pause(@PathVariable String key, @Valid @RequestBody PauseRequest body) {
        executor.paused(key, body.paused(), body.reason());
        return ApiResponse.ok(body.paused() ? "Job paused." : "Job resumed.");
    }
}
