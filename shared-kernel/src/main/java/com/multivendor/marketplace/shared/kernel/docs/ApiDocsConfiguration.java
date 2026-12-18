package com.multivendor.marketplace.shared.kernel.docs;

import com.multivendor.marketplace.shared.kernel.api.ApiMessages;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * OpenAPI documents for a service, in two groups:
 * <ul>
 *   <li>{@code public}: {@code /api/**}, what the frontend consumes, shown in the gateway's Swagger UI;</li>
 *   <li>{@code internal}: {@code /internal/**}, service-to-service, reachable only on the private network.</li>
 * </ul>
 * Every operation documents the success envelope (from its return type) and the error envelope for each status it
 * can produce, with the exact error codes of this service for that status.
 */
public final class ApiDocsConfiguration {

    static final String BEARER = "bearerAuth";
    static final String ERROR_SCHEMA = "ApiErrorResponse";

    private ApiDocsConfiguration() {
    }

    public static GroupedOpenApi group(String name, String pathPattern, String serviceName, String serverUrl,
                                       List<ErrorCode> serviceCodes) {
        return GroupedOpenApi.builder()
                .group(name)
                .pathsToMatch(pathPattern)
                .addOpenApiCustomizer(customizer(name, serviceName, serverUrl, serviceCodes))
                .addOperationCustomizer(ApiDocsConfiguration::planFeature)
                .build();
    }

    static OpenApiCustomizer customizer(String group, String serviceName, String serverUrl, List<ErrorCode> serviceCodes) {
        Map<Integer, List<ErrorCode>> byStatus = byStatus(serviceCodes);
        return openApi -> {
            openApi.info(new Info().title(serviceName + " — " + group + " API").version("v1").description(overview(group)));
            if (serverUrl != null && !serverUrl.isBlank() && "public".equals(group)) {
                openApi.servers(List.of(new Server().url(serverUrl).description("API gateway")));
            }
            Components components = openApi.getComponents() == null ? new Components() : openApi.getComponents();
            ModelConverters.getInstance().readAll(ApiDocsSchemas.ApiErrorResponse.class).forEach(components::addSchemas);
            components.addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")
                    .bearerFormat("JWT").description("public".equals(group)
                            ? "User access token from POST /api/v1/auth/login (15 minutes)."
                            : "Service token from auth-service's client-credentials endpoint, with the scope named on the operation."));
            openApi.components(components);
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                boolean secured = operation.getSecurity() == null || !operation.getSecurity().isEmpty();
                if (secured) {
                    operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER)));
                }
                document(operation, path, method, secured, byStatus);
            }));
        };
    }

    /** Names the plan feature an endpoint needs ({@code @RequiresFeature}) in its description and as {@code x-plan-feature}. */
    static Operation planFeature(Operation operation, org.springframework.web.method.HandlerMethod handler) {
        var required = handler.getMethodAnnotation(com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature.class);
        if (required == null) {
            required = org.springframework.core.annotation.AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(),
                    com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature.class);
        }
        if (required != null) {
            String note = "**Plan feature:** `" + required.value().name() + "` (" + required.value().description()
                    + "). Without it: 403 `FEATURE_NOT_IN_PLAN`.";
            operation.setDescription(operation.getDescription() == null || operation.getDescription().isBlank()
                    ? note : operation.getDescription() + "\n\n" + note);
            operation.addExtension("x-plan-feature", required.value().name());
        }
        return operation;
    }

    /** The marketplace header the gateway reads; documented on every public operation. */
    private static io.swagger.v3.oas.models.parameters.Parameter tenantHeader() {
        return new io.swagger.v3.oas.models.parameters.HeaderParameter().name("X-Tenant").required(false)
                .description("The marketplace's id (from `GET /api/v1/tenant/by-slug/{slug}`), or `platform` for the super-admin console. Not needed on a "
                        + "marketplace's own verified domain. The gateway turns it into `X-Tenant-Id`; a client-sent `X-Tenant-Id` is ignored.")
                .schema(new Schema<String>().type("string")).example("0193a000-0000-7000-8000-000000000001");
    }

    private static void document(Operation operation, String path, PathItem.HttpMethod method, boolean secured,
                                 Map<Integer, List<ErrorCode>> byStatus) {
        if (path.startsWith("/api/") && (operation.getParameters() == null
                || operation.getParameters().stream().noneMatch(p -> "X-Tenant".equals(p.getName())))) {
            operation.addParametersItem(tenantHeader());
        }
        ApiResponses responses = operation.getResponses() == null ? new ApiResponses() : operation.getResponses();
        boolean write = method != PathItem.HttpMethod.GET && method != PathItem.HttpMethod.HEAD;
        boolean hasInput = write || (operation.getParameters() != null && !operation.getParameters().isEmpty())
                || path.contains("{");
        List<Integer> statuses = new ArrayList<>();
        if (hasInput) {
            statuses.add(400);
        }
        if (secured) {
            statuses.add(401);
            statuses.add(403);
        }
        statuses.add(404);
        if (write) {
            statuses.add(409);
            statuses.add(413);
            statuses.add(415);
            statuses.add(422);
        }
        if (path.startsWith("/api/v1/auth/")) {
            statuses.add(429);
        }
        statuses.addAll(List.of(500, 503, 504));
        for (int status : statuses) {
            List<ErrorCode> codes = byStatus.getOrDefault(status, List.of());
            if (codes.isEmpty() && status != 500) {
                continue;
            }
            responses.putIfAbsent(String.valueOf(status), errorResponse(status, codes));
        }
        operation.setResponses(responses);
    }

    private static ApiResponse errorResponse(int status, List<ErrorCode> codes) {
        StringBuilder description = new StringBuilder(reason(status)).append("\n\nPossible `code` values:\n");
        for (ErrorCode code : codes) {
            description.append("\n- `").append(code.code()).append("` — ").append(code.defaultMessage());
        }
        if (status == 500) {
            description.append("\n\nThe message is always: \"Unable to proceed. Please try again or contact IT support at ")
                    .append(ApiMessages.supportEmail()).append(" with reference <traceId>.\"");
        }
        ErrorCode first = codes.isEmpty() ? CommonErrorCode.INTERNAL_ERROR : codes.getFirst();
        Map<String, Object> example = new LinkedHashMap<>();
        example.put("status", false);
        example.put("code", first.code());
        example.put("message", status == 500 ? ApiMessages.unableToProceed() : first.defaultMessage());
        example.put("data", null);
        example.put("errors", status == 400
                ? List.of(Map.of("field", "email", "code", "Email", "message", "must be a well-formed email address"))
                : null);
        example.put("timestamp", "2026-12-08T11:40:00Z");
        example.put("traceId", "6f1c2a9e-3b4d-4c55-9a2e-1f0b7c8d9e10");
        MediaType media = new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA))
                .addExamples(first.code(), new Example().value(example));
        return new ApiResponse().description(description.toString())
                .content(new Content().addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE, media));
    }

    private static Map<Integer, List<ErrorCode>> byStatus(List<ErrorCode> serviceCodes) {
        List<ErrorCode> all = new ArrayList<>(List.of(CommonErrorCode.values()));
        all.addAll(serviceCodes);
        return all.stream().collect(Collectors.groupingBy(c -> c.httpStatus().value(), TreeMap::new, Collectors.toList()));
    }

    private static String reason(int status) {
        return switch (status) {
            case 400 -> "The request is invalid. `errors` lists each field problem.";
            case 401 -> "Missing, expired or invalid access token.";
            case 403 -> "The token is valid but does not allow this action.";
            case 404 -> "The resource does not exist, or the caller may not know it exists.";
            case 409 -> "The action conflicts with the current state. Refresh and try again.";
            case 413 -> "The request body is too large.";
            case 415 -> "Send `Content-Type: application/json`.";
            case 422 -> "The request is well-formed but breaks a business rule.";
            case 429 -> "Too many attempts; see the `Retry-After` header.";
            case 500 -> "Unexpected failure. Internal details are never returned.";
            case 503 -> "A dependency is temporarily unavailable. Try again in a few minutes.";
            case 504 -> "The server took too long to respond. Try again in a few minutes.";
            default -> "Error.";
        };
    }

    private static String overview(String group) {
        String audience = "public".equals(group)
                ? "Consumed by the web and mobile clients through the API gateway."
                : "Service-to-service only; never routed by the gateway. Each operation needs a service token with the scope it names.";
        return audience + """


                ## Response envelope

                Every response — success or failure — has the same seven fields:

                | Field | Success | Failure |
                |---|---|---|
                | `status` | `true` | `false` |
                | `code` | `SUCCESS` | a stable error code |
                | `message` | what happened, e.g. "Product saved as a draft." | what went wrong and what to do |
                | `data` | the payload | `null` |
                | `errors` | `null` | field problems for `VALIDATION_FAILED`, else `null` |
                | `timestamp` | UTC time | UTC time |
                | `traceId` | correlation id (also `X-Request-Id`) | quote it when contacting support |

                ## Message rules

                - Success: a short past-tense sentence ending with a period.
                - Validation (400 `VALIDATION_FAILED`): always "Please correct the highlighted fields and try again."; details in `errors[]`.
                - Business rules (4xx): one or two sentences saying what is wrong and what to do.
                - Timeouts (504) and unavailable dependencies (503): ask to try again in a few minutes.
                - Anything unexpected (500): always "Unable to proceed. Please try again or contact IT support at <support email> with reference <traceId>."

                ## Marketplaces (tenants)

                Every marketplace has its own users, stores, products and orders; nothing is shared between them. Send the
                marketplace's id in `X-Tenant` (or call from its own domain). Tokens are issued for one marketplace and are
                refused in any other (403 `TENANT_MISMATCH`). The super-admin uses `X-Tenant: platform`.

                What a marketplace may use depends on its plan: an endpoint that names a **Plan feature** answers 403
                `FEATURE_NOT_IN_PLAN` without it, and plan limits answer 422 `QUOTA_EXCEEDED`. A suspended marketplace answers
                403 `TENANT_SUSPENDED`; one with an overdue subscription is read-only (403 `TENANT_READ_ONLY`); one still being
                set up answers 409 `TENANT_NOT_READY`.

                ## Lists

                Back-office lists return `PageResponse` (`page`, `size`, `totalElements`, ...). High-volume public lists return
                `CursorPage` (`content`, `nextCursor`, `hasMore`): pass `nextCursor` back as `cursor` for the next slice.
                """;
    }
}
