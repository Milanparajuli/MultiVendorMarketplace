package com.multivendor.marketplace.scheduler.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.scheduler.job.ScheduleAdmin;
import com.multivendor.marketplace.scheduler.job.ScheduleAdmin.JobSummary;
import com.multivendor.marketplace.scheduler.job.ScheduleAdmin.MarketplaceJob;
import com.multivendor.marketplace.scheduler.query.SchedulerQueryMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The platform owner's control over background jobs: what exists, when each runs for each marketplace, pauses,
 * "run now", and what happened. SUPER_ADMIN only, signed in at the platform level ({@code X-Tenant: platform}).
 *
 * <p>Jobs never fail because of what a marketplace may do: a job outside its plan, for a suspended
 * marketplace, or already running is SKIPPED with the reason and runs again on schedule.
 */
@RestController
@RequestMapping("/api/v1/platform")
@PreAuthorize("hasRole('SUPER_ADMIN') and T(com.multivendor.marketplace.shared.kernel.tenant.TenantContext).isPlatform()")
@Validated
public class PlatformJobController {

    private static final String JOB_KEY = "^[a-z][a-z0-9-]*\\.[a-z][a-z0-9-]*$";
    private static final String SAFE_TEXT = "^[^<>]*$";

    private final ScheduleAdmin admin;
    private final SchedulerQueryMapper queries;

    public PlatformJobController(ScheduleAdmin admin, SchedulerQueryMapper queries) {
        this.admin = admin;
        this.queries = queries;
    }

    /** @param every ISO-8601 interval (PT30S, PT5M, PT1H); or cron, 6 fields in the marketplace's time zone (0 30 3 * * *) */
    public record ScheduleRequest(Duration every, @Size(max = 100) @Pattern(regexp = "^[0-9*?/,#LW A-Z-]+$") String cron,
                                  @NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    /** @param until optional; the job resumes by itself then */
    public record PauseRequest(@NotBlank @Size(min = 5, max = 300) @Pattern(regexp = SAFE_TEXT) String reason, Instant until) {
    }

    /** Every job, its default schedule and bounds, whether it is paused everywhere, and how many marketplaces it keeps failing for. */
    @GetMapping("/jobs")
    public ApiResponse<List<JobSummary>> jobs() {
        return ApiResponse.ok(admin.jobs(), "Jobs loaded.");
    }

    /** Stop a job for every marketplace, e.g. while its service is repaired. */
    @PutMapping("/jobs/{jobKey}/pause")
    public ApiResponse<List<JobSummary>> pauseEverywhere(@PathVariable @Pattern(regexp = JOB_KEY) String jobKey, @Valid @RequestBody PauseRequest body) {
        admin.pauseEverywhere(jobKey, body.reason().strip());
        return ApiResponse.ok(admin.jobs(), "Job paused for every marketplace.");
    }

    @DeleteMapping("/jobs/{jobKey}/pause")
    public ApiResponse<List<JobSummary>> resumeEverywhere(@PathVariable @Pattern(regexp = JOB_KEY) String jobKey) {
        admin.resumeEverywhere(jobKey);
        return ApiResponse.ok(admin.jobs(), "Job resumed for every marketplace.");
    }

    /** A marketplace's jobs: schedule, pause, next run, last outcome, and whether one keeps failing. */
    @GetMapping("/tenants/{tenantId}/jobs")
    public ApiResponse<List<MarketplaceJob>> marketplaceJobs(@PathVariable UUID tenantId) {
        return ApiResponse.ok(admin.forMarketplace(tenantId), "Jobs loaded.");
    }

    /** Give this marketplace its own schedule for a job: an interval or a cron, never faster than the job allows. */
    @PutMapping("/tenants/{tenantId}/jobs/{jobKey}/schedule")
    public ApiResponse<MarketplaceJob> setSchedule(@PathVariable UUID tenantId, @PathVariable @Pattern(regexp = JOB_KEY) String jobKey,
                                                   @Valid @RequestBody ScheduleRequest body) {
        return ApiResponse.ok(admin.setSchedule(tenantId, jobKey, body.every(), body.cron(), body.reason().strip()), "Schedule saved.");
    }

    /** Back to the job's default schedule. */
    @DeleteMapping("/tenants/{tenantId}/jobs/{jobKey}/schedule")
    public ApiResponse<MarketplaceJob> clearSchedule(@PathVariable UUID tenantId, @PathVariable @Pattern(regexp = JOB_KEY) String jobKey) {
        return ApiResponse.ok(admin.clearSchedule(tenantId, jobKey), "Default schedule restored.");
    }

    /** Stop a job for this marketplace, optionally until a time. The owning service is told too, so nothing runs it. */
    @PutMapping("/tenants/{tenantId}/jobs/{jobKey}/pause")
    public ApiResponse<MarketplaceJob> pause(@PathVariable UUID tenantId, @PathVariable @Pattern(regexp = JOB_KEY) String jobKey,
                                             @Valid @RequestBody PauseRequest body) {
        return ApiResponse.ok(admin.pause(tenantId, jobKey, body.reason().strip(), body.until()), "Job paused.");
    }

    /** Resume a paused job; it runs soon, once, for whatever it missed. */
    @DeleteMapping("/tenants/{tenantId}/jobs/{jobKey}/pause")
    public ApiResponse<MarketplaceJob> resume(@PathVariable UUID tenantId, @PathVariable @Pattern(regexp = JOB_KEY) String jobKey) {
        return ApiResponse.ok(admin.resume(tenantId, jobKey), "Job resumed.");
    }

    /** Run a job for this marketplace now (after the current run, if one is in progress). 409 JOB_PAUSED while paused. */
    @PostMapping("/tenants/{tenantId}/jobs/{jobKey}/runs")
    public ApiResponse<MarketplaceJob> runNow(@PathVariable UUID tenantId, @PathVariable @Pattern(regexp = JOB_KEY) String jobKey) {
        return ApiResponse.ok(admin.runNow(tenantId, jobKey), "The job will run in a few seconds.");
    }

    /** What ran, newest first: outcome, items handled, duration, and why it was skipped or failed. Kept 30 days. */
    @GetMapping("/job-runs")
    public ApiResponse<CursorPage<SchedulerQueryMapper.RunRow>> runs(@RequestParam(required = false) UUID tenantId,
                                                                     @RequestParam(required = false) @Pattern(regexp = JOB_KEY) String jobKey,
                                                                     @RequestParam(required = false) @Pattern(regexp = "^(RUNNING|SUCCEEDED|SKIPPED|FAILED|UNREACHABLE|ABANDONED)$") String status,
                                                                     @RequestParam(required = false) String cursor,
                                                                     @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        Cursors.Position after = Cursors.decode(cursor);
        List<SchedulerQueryMapper.RunRow> rows = queries.runs(tenantId, jobKey, status, after == null ? null : after.at(),
                after == null ? null : after.id(), size + 1);
        boolean more = rows.size() > size;
        List<SchedulerQueryMapper.RunRow> page = more ? rows.subList(0, size) : rows;
        String next = more ? Cursors.encode(page.getLast().startedAt(), page.getLast().id()) : null;
        return ApiResponse.ok(new CursorPage<>(page, next, more), "Job runs loaded.");
    }
}
