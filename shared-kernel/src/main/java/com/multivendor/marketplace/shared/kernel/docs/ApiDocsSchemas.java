package com.multivendor.marketplace.shared.kernel.docs;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/** Documentation-only shapes. At runtime these are produced by {@code ApiResponse}; the fields are identical. */
final class ApiDocsSchemas {

    private ApiDocsSchemas() {
    }

    @Schema(name = "ApiErrorResponse", description = "Every failure has this shape. Only the values change.")
    record ApiErrorResponse(
            @Schema(description = "Always false for errors.", example = "false", requiredMode = Schema.RequiredMode.REQUIRED)
            boolean status,
            @Schema(description = "Stable error code to branch on in the client.", example = "VALIDATION_FAILED",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String code,
            @Schema(description = "Safe to show to the user.", example = "Please correct the highlighted fields and try again.",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            String message,
            @Schema(description = "Always null for errors.", nullable = true, types = {"null"}, requiredMode = Schema.RequiredMode.REQUIRED)
            Object data,
            @Schema(description = "Field problems for VALIDATION_FAILED and some business rules; otherwise null.", nullable = true,
                    requiredMode = Schema.RequiredMode.REQUIRED)
            List<ApiFieldError> errors,
            @Schema(description = "When the response was produced (UTC).", example = "2026-12-08T11:40:00Z",
                    requiredMode = Schema.RequiredMode.REQUIRED)
            Instant timestamp,
            @Schema(description = "Correlation id, also in the X-Request-Id header. Quote it when contacting support.",
                    example = "6f1c2a9e-3b4d-4c55-9a2e-1f0b7c8d9e10", requiredMode = Schema.RequiredMode.REQUIRED)
            String traceId) {
    }
}
