package com.multivendor.marketplace.scheduler.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;
import org.springframework.web.service.annotation.PutExchange;

import java.time.Instant;
import java.util.UUID;

/** A service's job endpoints (shared-persistence InternalJobController), for the marketplace in X-Tenant-Id. Scope jobs.run. */
@HttpExchange("/internal/v1/jobs")
public interface ServiceJobsClient {

    @PostExchange("/{key}/runs")
    ApiResponse<RunResult> run(@PathVariable String key, @RequestBody RunRequest body);

    @PutExchange("/{key}/pause")
    ApiResponse<Void> pause(@PathVariable String key, @RequestBody PauseRequest body);

    record RunRequest(UUID runId, String trigger, int maxSeconds, int maxItems, Instant nextExpectedAt) {
    }

    /** @param outcome SUCCEEDED, SKIPPED or FAILED */
    record RunResult(String outcome, int processed, boolean more, String note) {
    }

    record PauseRequest(boolean paused, String reason) {
    }
}
