package com.multivendor.marketplace.shared.test;

import com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Import into a service's test support: the test marketplace ({@link TestTenant}) gets its schema, replaces
 * tenant-service, and is sent by every MockMvc request unless the request sets its own {@code X-Tenant-Id}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TenantTestConfiguration {

    @Bean
    @Primary
    TestTenant testTenant(ObjectProvider<TenantEntitlements> entitlements) {
        return new TestTenant(entitlements);
    }

    /** The test marketplace's database is reached with the test container's superuser login; no tenant-service needed. */
    @Bean
    com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRoutes testMarketplaceRoutes(javax.sql.DataSource dataSource) {
        if (dataSource instanceof com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource routed) {
            return new com.multivendor.marketplace.shared.persistence.tenant.DerivedRoutes(routed.databases().base());
        }
        return new com.multivendor.marketplace.shared.persistence.tenant.DerivedRoutes((com.zaxxer.hikari.HikariDataSource) dataSource);
    }

    @Bean
    SmartInitializingSingleton testTenantSchema(ObjectProvider<MarketplaceRegistry> schemas) {
        return () -> schemas.ifAvailable(s -> s.prepare(TestTenant.KEY));
    }

    @Bean
    MockMvcBuilderCustomizer testTenantHeader() {
        return builder -> builder.defaultRequest(MockMvcRequestBuilders.get("/").header(TenantContext.HEADER, TestTenant.KEY));
    }
}
