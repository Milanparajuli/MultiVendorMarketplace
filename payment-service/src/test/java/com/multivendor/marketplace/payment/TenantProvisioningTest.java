package com.multivendor.marketplace.payment;

import com.multivendor.marketplace.shared.test.TenantProvisioningCheck;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** A new marketplace gets its schema here when tenant-service announces it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(PaymentTestSupport.class)
class TenantProvisioningTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        // Replace audit_log with a domain table once the service has one.
        TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                PaymentTestSupport.serviceToken("tenant-service", "internal events.deliver"), "payment_attempts");
    }

    @Autowired
    com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas;
    @Autowired
    org.springframework.transaction.support.TransactionTemplate tx;

    /**
     * Each marketplace is in its own database: a connection for one marketplace opens that database (in this
     * service's schema), so another marketplace's rows are not there to read, whatever the query.
     */
    @Test
    void eachMarketplaceHasItsOwnDatabase() {
        String a = com.multivendor.marketplace.shared.persistence.UuidV7.generate().toString();
        String b = com.multivendor.marketplace.shared.persistence.UuidV7.generate().toString();
        schemas.prepare(a);
        schemas.prepare(b);
        java.util.function.Function<String, String> where = key -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(key,
                () -> jdbc.sql("select current_database() || '.' || current_schema()").query(String.class).single());
        org.assertj.core.api.Assertions.assertThat(where.apply(a)).isEqualTo("mvm_t_" + a.replace("-", "") + ".payment_service");
        org.assertj.core.api.Assertions.assertThat(where.apply(b)).isEqualTo("mvm_t_" + b.replace("-", "") + ".payment_service");

        com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(a, () -> jdbc.sql(
                "insert into audit_log (id, action, entity_type, entity_id, actor, occurred_at) values (gen_random_uuid(), 'ISOLATION_CHECK', 'TEST', 'x', 'test', now())").update());
        java.util.function.Function<String, Long> rows = key -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(key,
                () -> jdbc.sql("select count(*) from audit_log where action = 'ISOLATION_CHECK'").query(Long.class).single());
        org.assertj.core.api.Assertions.assertThat(rows.apply(a)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(rows.apply(b)).isZero();
        // Switching marketplace inside a transaction cannot reach the first marketplace's database: refused.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(a,
                        () -> tx.executeWithoutResult(status -> com.multivendor.marketplace.shared.kernel.tenant.TenantContext.run(b,
                                () -> jdbc.sql("select count(*) from audit_log").query(Long.class).single()))))
                .hasStackTraceContaining("Connection of marketplace " + a);
        // Nor does the service's own database hold any marketplace table.
        org.assertj.core.api.Assertions.assertThat(com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(null, () -> jdbc.sql(
                "select count(*) from information_schema.tables where table_name = 'payment_attempts'").query(Long.class).single())).isZero();
    }

    /** Marketplaces created before this service existed (or whose event it missed) are set up by the catch-up. */
    @Test
    void marketplacesThatPredateTheServiceAreSetUpAndTheirJobsSkipUntilThen() throws Exception {
        java.util.UUID old = com.multivendor.marketplace.shared.persistence.UuidV7.generate();
        java.util.UUID suspended = com.multivendor.marketplace.shared.persistence.UuidV7.generate();
        java.util.UUID closed = com.multivendor.marketplace.shared.persistence.UuidV7.generate();
        java.util.UUID settingUp = com.multivendor.marketplace.shared.persistence.UuidV7.generate();

        // Before: a job for it is skipped with the reason, not failed.
        String run = "{\"runId\":\"" + java.util.UUID.randomUUID() + "\",\"trigger\":\"SCHEDULED\",\"maxSeconds\":30,\"maxItems\":10}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/internal/v1/jobs/payment.reconcile/runs")
                        .header("Authorization", "Bearer " + PaymentTestSupport.serviceToken("scheduler-service", "internal jobs.run"))
                        .header("X-Tenant-Id", old.toString())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(run))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.outcome").value("SKIPPED"));

        com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient directory = new com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient() {
            @Override
            public com.multivendor.marketplace.shared.kernel.api.ApiResponse<com.multivendor.marketplace.shared.kernel.tenant.Entitlements> entitlements(java.util.UUID id) {
                throw new UnsupportedOperationException();
            }

            @Override
            public com.multivendor.marketplace.shared.kernel.api.ApiResponse<ResolvedTenant> resolve(String slug, String host) {
                throw new UnsupportedOperationException();
            }

            @Override
            public com.multivendor.marketplace.shared.kernel.api.ApiResponse<java.util.List<MarketplaceEntry>> list() {

                return com.multivendor.marketplace.shared.kernel.api.ApiResponse.ok(java.util.List.of(
                        new MarketplaceEntry(old, "old-shop", com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.ACTIVE),
                        new MarketplaceEntry(suspended, "late-payer", com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.SUSPENDED),
                        new MarketplaceEntry(closed, "gone", com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.TERMINATED),
                        new MarketplaceEntry(settingUp, "new-shop", com.multivendor.marketplace.shared.kernel.tenant.TenantStatus.PROVISIONING)), "ok");
            }

            @Override
            public com.multivendor.marketplace.shared.kernel.api.ApiResponse<Void> ready(java.util.UUID id, String service) {
                throw new UnsupportedOperationException();
            }

            @Override
            public com.multivendor.marketplace.shared.kernel.api.ApiResponse<DatabaseRoute> database(java.util.UUID id, DatabaseRouteRequest body) {
                throw new UnsupportedOperationException();   // the test's databases are reached through derived routes
            }
        };
        var catchUp = new com.multivendor.marketplace.shared.persistence.tenant.TenantCatchUp(schemas, directory, java.util.List.of(),
                "payment-service", java.time.Duration.ZERO, java.time.Duration.ZERO);
        org.assertj.core.api.Assertions.assertThat(catchUp.run()).isEqualTo(2);
        org.assertj.core.api.Assertions.assertThat(schemas.holds(old.toString())).isTrue();
        org.assertj.core.api.Assertions.assertThat(schemas.holds(suspended.toString())).isTrue();
        // Closed: left alone. Still being set up: its own event does it.
        org.assertj.core.api.Assertions.assertThat(schemas.holds(closed.toString())).isFalse();
        org.assertj.core.api.Assertions.assertThat(schemas.holds(settingUp.toString())).isFalse();
        org.assertj.core.api.Assertions.assertThat(com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(old.toString(), () -> jdbc.sql(
                "select count(*) from information_schema.tables where table_schema = current_schema() and table_name = 'manual_payments'")
                .query(Long.class).single())).isEqualTo(1);
        // Nothing left to do the second time.
        org.assertj.core.api.Assertions.assertThat(catchUp.run()).isZero();
    }
}
