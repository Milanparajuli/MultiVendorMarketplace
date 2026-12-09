package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.security.TokenClaims;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Decides which marketplace a request belongs to, refuses it if that marketplace may not be used, and makes it
 * current for the rest of the request. Runs after token authentication.
 *
 * <ul>
 *   <li>User tokens: the tenant is the token's {@code tid}. A different {@code X-Tenant-Id} (from the gateway,
 *       resolved from the host or the client's marketplace header) means the token belongs to another
 *       marketplace: 403 TENANT_MISMATCH. Sessions never cross marketplaces.</li>
 *   <li>Anonymous requests: the tenant is {@code X-Tenant-Id}.</li>
 *   <li>Service tokens: the tenant is {@code X-Tenant-Id} if given (internal clients forward it); events carry
 *       their own.</li>
 * </ul>
 * Suspended or terminated marketplaces are refused, overdue ones are read-only, ones still being set up are
 * refused with 409. Service calls are let through so that clean-up keeps working.
 */
public class TenantFilter extends OncePerRequestFilter {

    private final TenantEntitlements entitlements;
    private final TenancyProperties properties;
    private final ApiResponseWriter writer;

    public TenantFilter(TenantEntitlements entitlements, TenancyProperties properties, ApiResponseWriter writer) {
        this.entitlements = entitlements;
        this.properties = properties;
        this.writer = writer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(TenantContext.HEADER);
        String requested;
        try {
            requested = header == null || header.isBlank() ? null : TenantContext.normalize(header);
        } catch (IllegalArgumentException ex) {
            refuse(response, TenantErrorCode.TENANT_NOT_FOUND);
            return;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean service = false;
        String tenant = requested;
        if (auth instanceof JwtAuthenticationToken jwt) {
            service = TokenClaims.TYPE_SERVICE.equals(jwt.getToken().getClaimAsString(TokenClaims.TOKEN_TYPE));
            if (!service) {
                String claim = jwt.getToken().getClaimAsString(TenantContext.CLAIM);
                String tokenTenant;
                try {
                    tokenTenant = claim == null ? null : TenantContext.normalize(claim);
                } catch (IllegalArgumentException ex) {
                    tokenTenant = null;
                }
                if (tokenTenant == null || (requested != null && !requested.equals(tokenTenant))) {
                    refuse(response, TenantErrorCode.TENANT_MISMATCH);
                    return;
                }
                tenant = tokenTenant;
            }
        }

        if (tenant == null) {
            if (properties.requireTenant() && !service && request.getRequestURI().startsWith("/api/")) {
                refuse(response, TenantErrorCode.TENANT_NOT_FOUND);
                return;
            }
        } else if (TenantContext.PLATFORM.equals(tenant)) {
            if (!properties.allowPlatform()) {
                refuse(response, TenantErrorCode.TENANT_NOT_FOUND);
                return;
            }
        } else if (!service) {
            try {
                ErrorCode refusal = refusal(entitlements.of(UUID.fromString(tenant)).status(), request.getMethod());
                if (refusal != null) {
                    refuse(response, refusal);
                    return;
                }
            } catch (BusinessException ex) {
                refuse(response, ex.getErrorCode());
                return;
            }
        }

        String previous = TenantContext.current();
        TenantContext.set(tenant);
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.set(previous);
        }
    }

    static ErrorCode refusal(TenantStatus status, String method) {
        return switch (status) {
            case ACTIVE -> null;
            case PROVISIONING -> TenantErrorCode.TENANT_NOT_READY;
            case SUSPENDED, TERMINATED -> TenantErrorCode.TENANT_SUSPENDED;
            case OVERDUE -> HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method) ? null : TenantErrorCode.TENANT_READ_ONLY;
        };
    }

    private void refuse(HttpServletResponse response, ErrorCode code) throws IOException {
        writer.writeError(response, code, code.defaultMessage());
    }
}
