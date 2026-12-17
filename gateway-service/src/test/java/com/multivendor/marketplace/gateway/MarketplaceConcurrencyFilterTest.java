package com.multivendor.marketplace.gateway;

import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** One busy marketplace is held at its limit; other marketplaces and requests without one pass. */
class MarketplaceConcurrencyFilterTest {

    final MarketplaceConcurrencyFilter filter = new MarketplaceConcurrencyFilter(2, new ApiResponseWriter(JsonMapper.builder().build()));

    static MockHttpServletRequest request(String tenant) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/products");
        if (tenant != null) {
            request.addHeader("X-Tenant-Id", tenant);
        }
        return request;
    }

    @Test
    void aMarketplaceOverItsLimitGets429WhileOthersPass() throws Exception {
        CountDownLatch inside = new CountDownLatch(2), release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        for (int i = 0; i < 2; i++) {
            pool.submit(() -> {
                filter.doFilter(request("busy"), new MockHttpServletResponse(), (req, res) -> {
                    inside.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                });
                return null;
            });
        }
        assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(filter.inFlight("busy")).isEqualTo(2);

        MockHttpServletResponse third = new MockHttpServletResponse();
        filter.doFilter(request("busy"), third, (req, res) -> ((MockHttpServletResponse) res).setStatus(200));
        assertThat(third.getStatus()).isEqualTo(429);
        assertThat(third.getHeader("Retry-After")).isEqualTo("1");
        assertThat(third.getContentAsString()).contains("TOO_MANY_REQUESTS");

        for (String other : new String[]{"quiet", null}) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request(other), response, (req, res) -> ((MockHttpServletResponse) res).setStatus(200));
            assertThat(response.getStatus()).isEqualTo(200);
        }

        release.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        assertThat(filter.inFlight("busy")).isZero();           // permits come back when requests finish
    }
}
