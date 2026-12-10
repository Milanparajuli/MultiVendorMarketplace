package com.multivendor.marketplace.shared.test;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every service must set up a new marketplace when tenant-service announces it: receive the event (it needs an
 * inbox), create and migrate its schema in the marketplace's own database, run its initialisers, and report ready. Each service's tests call
 * {@link #newMarketplaceIsSetUp} so a missing table or migration fails the build, not the first real marketplace.
 */
public final class TenantProvisioningCheck {

    private TenantProvisioningCheck() {
    }

    /**
     * @param tenantServiceToken a service token for subject {@code tenant-service} with scope {@code events.deliver}
     * @param tenantTable        a table of this service that every marketplace schema has
     */
    public static void newMarketplaceIsSetUp(MockMvc mvc, JdbcClient jdbc, String tenantServiceToken, String tenantTable) throws Exception {
        UUID tenant = UUID.randomUUID();
        String event = """
                {"id":"%s","type":"tenant.created","aggregateId":"%s","source":"tenant-service","occurredAt":"%s",
                 "payload":{"tenantId":"%s","slug":"check-%s","planCode":"STARTER"},"tenant":"%s"}"""
                .formatted(UUID.randomUUID(), tenant, Instant.now(), tenant, tenant.toString().substring(0, 8), tenant);
        for (int delivery = 0; delivery < 2; delivery++) {    // a redelivery must be harmless
            mvc.perform(post("/internal/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer " + tenantServiceToken)
                    .contentType(MediaType.APPLICATION_JSON).content(event)).andExpect(status().is2xxSuccessful());
        }
        // The marketplace has its own database; this service's schema there must have the table.
        Long tables = TenantContext.call(tenant.toString(), () -> jdbc.sql("""
                        select count(*) from information_schema.tables
                        where table_catalog = current_database() and table_schema = current_schema() and table_name = :table""")
                .param("table", tenantTable).query(Long.class).single());
        String database = TenantContext.call(tenant.toString(), () -> jdbc.sql("select current_database()").query(String.class).single());
        if (tables != 1 || !database.equals("mvm_t_" + tenant.toString().replace("-", ""))) {
            throw new AssertionError("Marketplace " + tenant + " has no table " + tenantTable + " in its own database after tenant.created");
        }
    }
}
