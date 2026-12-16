package com.multivendor.marketplace.shared.kernel.tenant;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenancyTest {

    final UUID tenantA = UUID.randomUUID();
    final UUID tenantB = UUID.randomUUID();
    final AtomicReference<TenantStatus> status = new AtomicReference<>(TenantStatus.ACTIVE);
    final AtomicInteger calls = new AtomicInteger();
    final AtomicReference<RuntimeException> failure = new AtomicReference<>();
    final AtomicReference<Long> version = new AtomicReference<>(1L);

    final TenantDirectoryClient directory = new TenantDirectoryClient() {
        @Override
        public ApiResponse<Entitlements> entitlements(UUID tenantId) {
            calls.incrementAndGet();
            if (failure.get() != null) {
                throw failure.get();
            }
            return ApiResponse.ok(new Entitlements(tenantId, "shop", "Shop", status.get(), version.get(), Set.of(Feature.COUPONS),
                    Map.of(Quota.MAX_PRODUCTS, 10L)), "ok");
        }

        @Override
        public ApiResponse<ResolvedTenant> resolve(String slug, String host) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ApiResponse<java.util.List<MarketplaceEntry>> list() {
            throw new UnsupportedOperationException();
        }

        @Override
        public ApiResponse<Void> ready(UUID tenantId, String service) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ApiResponse<DatabaseRoute> database(UUID tenantId, DatabaseRouteRequest body) {
            throw new UnsupportedOperationException();
        }
    };
    final TenantEntitlements entitlements = new TenantEntitlements(directory, Duration.ofMinutes(10), Clock.fixed(Instant.now(), ZoneOffset.UTC));

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void thePlatformLevelHasNoPlanAndNeverAsksTenantService() {
        TenantDirectoryClient unreachable = org.mockito.Mockito.mock(TenantDirectoryClient.class);
        TenantEntitlements entitlements = new TenantEntitlements(unreachable, Duration.ofMinutes(10), Clock.systemUTC());
        TenantContext.run(TenantContext.PLATFORM, () -> {
            assertThat(entitlements.has(Feature.DEVICE_MANAGEMENT)).isTrue();
            assertThat(entitlements.current().limit(Quota.MAX_PRODUCTS)).isNull();
        });
        org.mockito.Mockito.verifyNoInteractions(unreachable);
    }

    @Test
    void onlyUuidsAndPlatformAreTenantKeys() {
        assertThat(TenantContext.normalize(tenantA.toString().toUpperCase())).isEqualTo(tenantA.toString());
        assertThat(TenantContext.normalize("platform")).isEqualTo("platform");
        for (String bad : new String[]{"public", "t_x\"; drop schema public; --", "", "../other", "00000000-0000-0000-0000-00000000000g"}) {
            assertThatThrownBy(() -> TenantContext.normalize(bad)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    /** No answer and an error answer follow one rule: the last copy for one more maxAge, then 503. */
    @Test
    void tenantServiceOutageUsesTheLastCopyForALimitedTime() {
        java.util.concurrent.atomic.AtomicReference<Instant> now = new java.util.concurrent.atomic.AtomicReference<>(Instant.parse("2026-12-16T10:00:00Z"));
        Clock moving = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return now.get(); }
        };
        TenantEntitlements cache = new TenantEntitlements(directory, Duration.ofMinutes(10), moving);
        assertThat(cache.of(tenantA).status()).isEqualTo(TenantStatus.ACTIVE);

        for (RuntimeException outage : new RuntimeException[]{
                new org.springframework.web.client.ResourceAccessException("Connection refused"),
                new BusinessException(com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.SERVICE_UNAVAILABLE)}) {
            failure.set(outage);
            now.set(Instant.parse("2026-12-16T10:15:00Z"));      // copy expired 5 min ago: still served
            assertThat(cache.of(tenantA).status()).isEqualTo(TenantStatus.ACTIVE);
            now.set(Instant.parse("2026-12-16T10:21:00Z"));      // older than twice maxAge: refused
            assertThatThrownBy(() -> cache.of(tenantA)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> cache.of(tenantB)).isInstanceOf(BusinessException.class);   // never seen
            failure.set(null);
            now.set(Instant.parse("2026-12-16T10:00:00Z"));
            cache.changed(tenantA, Long.MAX_VALUE);
            assertThat(cache.of(tenantA).status()).isEqualTo(TenantStatus.ACTIVE);
        }
    }

    @Test
    void contextIsRestoredAfterNestedWork() {
        TenantContext.run(tenantA.toString(), () -> {
            TenantContext.run(tenantB.toString(), () -> assertThat(TenantContext.requireTenantId()).isEqualTo(tenantB));
            assertThat(TenantContext.requireTenantId()).isEqualTo(tenantA);
        });
        assertThat(TenantContext.current()).isNull();
        TenantContext.run("platform", () -> assertThatThrownBy(TenantContext::requireTenantId).isInstanceOf(BusinessException.class));
    }

    @Test
    void aTokenFromOneMarketplaceIsRefusedInAnother() throws Exception {
        signIn(tenantA.toString());
        assertThat(filter(tenantB.toString(), "GET", false)).isEqualTo("TENANT_MISMATCH");
        assertThat(filter(tenantA.toString(), "GET", false)).isEqualTo(tenantA.toString());
        // No header (direct call): the token decides.
        assertThat(filter(null, "GET", false)).isEqualTo(tenantA.toString());
        // A user token without a tenant is refused.
        signIn(null);
        assertThat(filter(tenantA.toString(), "GET", false)).isEqualTo("TENANT_MISMATCH");
        // A platform (super-admin) token is refused where the platform level is not served.
        signIn("platform");
        assertThat(filter("platform", "GET", false)).isEqualTo("TENANT_NOT_FOUND");
        assertThat(filter("platform", "GET", true)).isEqualTo("platform");
    }

    @Test
    void marketplaceStatusDecidesWhatIsAllowed() throws Exception {
        assertThat(filter(tenantA.toString(), "GET", false)).isEqualTo(tenantA.toString());
        assertThat(filter("not-a-tenant", "GET", false)).isEqualTo("TENANT_NOT_FOUND");
        assertThat(filter(null, "GET", false)).isEqualTo("TENANT_NOT_FOUND");
        assertThat(TenantFilter.refusal(TenantStatus.OVERDUE, "GET")).isNull();
        assertThat(TenantFilter.refusal(TenantStatus.OVERDUE, "POST")).isEqualTo(TenantErrorCode.TENANT_READ_ONLY);
        assertThat(TenantFilter.refusal(TenantStatus.SUSPENDED, "GET")).isEqualTo(TenantErrorCode.TENANT_SUSPENDED);
        assertThat(TenantFilter.refusal(TenantStatus.PROVISIONING, "GET")).isEqualTo(TenantErrorCode.TENANT_NOT_READY);
    }

    @Test
    void entitlementsAreCachedUntilANewerVersionIsAnnounced() {
        assertThat(entitlements.of(tenantA).has(Feature.COUPONS)).isTrue();
        entitlements.of(tenantA);
        assertThat(calls).hasValue(1);
        entitlements.changed(tenantA, 1);           // same version: nothing to reload
        entitlements.of(tenantA);
        assertThat(calls).hasValue(1);
        version.set(2L);
        entitlements.changed(tenantA, 2);
        assertThat(entitlements.of(tenantA).version()).isEqualTo(2);
        assertThat(calls).hasValue(2);
    }

    @Test
    void aRefusedReloadAndAnUnknownTenantFailWith503() {
        entitlements.of(tenantA);
        failure.set(new BusinessException(CommonErrorCode.SERVICE_UNAVAILABLE));
        entitlements.changed(tenantA, 5);           // forces a reload, which fails
        assertThatThrownBy(() -> entitlements.of(tenantA)).isInstanceOf(BusinessException.class);
        // How long the last copy is used is tenantServiceOutageUsesTheLastCopyForALimitedTime.
        assertThatThrownBy(() -> entitlements.of(UUID.randomUUID())).isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode()).isEqualTo(CommonErrorCode.SERVICE_UNAVAILABLE);
    }

    private void signIn(String tid) {
        Jwt.Builder jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject(UUID.randomUUID().toString()).claim("token_type", "user");
        if (tid != null) {
            jwt.claim("tid", tid);
        }
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt.build()));
    }

    /** @return the tenant current inside the chain, or the refusal code */
    private String filter(String header, String method, boolean allowPlatform) throws Exception {
        TenantFilter filter = new TenantFilter(entitlements, new TenancyProperties(true, "http://x", allowPlatform, true, null),
                new ApiResponseWriter(new JsonMapper()));
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/things");
        if (header != null) {
            request.addHeader(TenantContext.HEADER, header);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(request, response, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                seen.set(TenantContext.current());
            }
        });
        assertThat(TenantContext.current()).isNull();
        if (seen.get() != null) {
            return seen.get();
        }
        return new JsonMapper().readTree(response.getContentAsString()).get("code").asString();
    }
}
