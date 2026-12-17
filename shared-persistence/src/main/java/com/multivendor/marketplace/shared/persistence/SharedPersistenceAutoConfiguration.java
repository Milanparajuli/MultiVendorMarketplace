package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.SharedKernelAutoConfiguration;
import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import com.multivendor.marketplace.shared.persistence.event.InboundEventController;
import com.multivendor.marketplace.shared.persistence.event.InboundEventService;
import com.multivendor.marketplace.shared.persistence.event.OutboxProperties;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.persistence.event.OutboxRelay;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.multivendor.marketplace.shared.persistence.mybatis.MyBatisDefaults;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.List;
import java.util.function.Supplier;

/** Registers the shared persistence beans in every service that owns a database. */
@AutoConfiguration(after = SharedKernelAutoConfiguration.class,
        beforeName = "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration")
public class SharedPersistenceAutoConfiguration {

    /**
     * Every service keeps its own tables in its own schema of {@code mvm_platform} ({@code spring.liquibase.default-schema}).
     * Liquibase does not create that schema: the database set-up does (infra/postgres/init); where it is missing and
     * the login may create it (tests, a new service locally), it is created here before Liquibase runs.
     */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnClass(name = "liquibase.integration.spring.SpringLiquibase")
    static org.springframework.beans.factory.config.BeanPostProcessor platformSchemaBootstrap() {
        return new org.springframework.beans.factory.config.BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof liquibase.integration.spring.SpringLiquibase liquibase && liquibase.getDefaultSchema() != null) {
                    com.multivendor.marketplace.shared.persistence.tenant.PlatformSchemas.ensure(liquibase.getDataSource(), liquibase.getDefaultSchema());
                }
                return bean;
            }
        };
    }

    @Bean
    DataExceptionHandler dataExceptionHandler() {
        return new DataExceptionHandler();
    }

    @Bean
    MyBatisDefaults myBatisDefaults() {
        return new MyBatisDefaults();
    }

    @Bean
    @ConditionalOnProperty("mvm.crypto.data-key")
    FieldEncryptor fieldEncryptor(@Value("${mvm.crypto.data-key}") String key) {
        return new FieldEncryptor(key);
    }

    /** Publishing: enabled with {@code mvm.outbox.source}; delivery needs the internal client. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.outbox", name = "source")
    @EnableConfigurationProperties(OutboxProperties.class)
    @EnableScheduling
    static class OutboxConfiguration {

        @Bean
        com.multivendor.marketplace.shared.persistence.event.OutboxSignals outboxSignals() {
            return new com.multivendor.marketplace.shared.persistence.event.OutboxSignals();
        }

        @Bean
        OutboxPublisher outboxPublisher(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties, Clock clock,
                                        com.multivendor.marketplace.shared.persistence.event.OutboxSignals signals) {
            return new OutboxPublisher(jdbc, jsonMapper, properties, clock, signals);
        }

        @Bean
        @ConditionalOnBean(InternalRestClientFactory.class)
        @ConditionalOnProperty(prefix = "mvm.outbox", name = "relay-enabled", havingValue = "true", matchIfMissing = true)
        OutboxRelay outboxRelay(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties,
                                InternalRestClientFactory clients, PlatformTransactionManager transactionManager, Clock clock,
                                com.multivendor.marketplace.shared.persistence.event.OutboxSignals signals,
                                org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas) {
            return new OutboxRelay(jdbc, jsonMapper, properties, clients, new TransactionTemplate(transactionManager), clock,
                    signals, marketplaces(schemas));
        }
    }

    /** Receiving: active when the service declares an {@link EventHandler} or takes part in tenancy (tenant events). */
    @Configuration(proxyBeanMethods = false)
    @org.springframework.context.annotation.Conditional(ReceivesEvents.class)
    @EnableScheduling
    static class InboxConfiguration {

        @Bean
        InboundEventService inboundEventService(JdbcClient jdbc, List<EventHandler> handlers, Clock clock,
                                                org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas) {
            return new InboundEventService(jdbc, handlers, clock, marketplaces(schemas));
        }

        @Bean
        InboundEventController inboundEventController(InboundEventService service,
                                                      org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas) {
            return new InboundEventController(service, schemas);
        }
    }

    /** The marketplaces whose own databases this service uses; none without database-per-marketplace. */
    static java.util.function.Supplier<List<String>> marketplaces(
            org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas) {
        return () -> {
            var s = schemas.getIfAvailable();
            return s == null ? List.of() : s.marketplaces();
        };
    }

    static class ReceivesEvents extends org.springframework.boot.autoconfigure.condition.AnyNestedCondition {
        ReceivesEvents() {
            super(ConfigurationPhase.REGISTER_BEAN);
        }

        @ConditionalOnBean(EventHandler.class)
        static class HasHandler {
        }

        @ConditionalOnProperty(prefix = "mvm.tenancy", name = "enabled", havingValue = "true")
        static class TenancyEnabled {
        }
    }

    /** Every tenant-aware service drops cached entitlements when tenant-service announces a change. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.tenancy", name = "enabled", havingValue = "true")
    static class TenantEventsConfiguration {

        @Bean
        EventHandler tenantEntitlementsChangedHandler(com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
            return com.multivendor.marketplace.shared.persistence.tenant.TenantEventHandlers.entitlementsChanged(entitlements);
        }
    }

    /**
     * Database per marketplace ({@code mvm.tenancy.database-per-marketplace=true}): the data source connects to the current
     * marketplace's own database, in this service's schema there ({@link com.multivendor.marketplace.shared.persistence.tenant.MarketplaceDatabases});
     * the schema is created when the marketplace is announced, and kept at this version by
     * {@link com.multivendor.marketplace.shared.persistence.tenant.MarketplaceMigrations} and on first use.
     * Limits per instance: {@code mvm.tenancy.pool-size} connections to one marketplace's database (default 3),
     * {@code mvm.tenancy.max-connections} to all of them together (20), {@code mvm.tenancy.max-pools} open marketplace
     * pools (50), {@code mvm.tenancy.connection-wait} before a 503 {@code MARKETPLACE_BUSY} (2s), and
     * {@code mvm.tenancy.pool-unused-after} before an unused pool is closed (5m).
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.tenancy", name = "database-per-marketplace", havingValue = "true")
    static class DatabasePerMarketplaceConfiguration {

        @Bean
        static org.springframework.beans.factory.config.BeanPostProcessor tenantSchemaDataSourceWrapper(org.springframework.core.env.Environment env) {
            return new org.springframework.beans.factory.config.BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof javax.sql.DataSource ds
                            && !(bean instanceof com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource)) {
                        if (!(ds instanceof com.zaxxer.hikari.HikariDataSource hikari)) {
                            throw new IllegalStateException("A database per marketplace needs the Hikari pool; got " + ds.getClass().getName());
                        }
                        String service = env.getRequiredProperty("spring.application.name");
                        var settings = new com.multivendor.marketplace.shared.persistence.tenant.MarketplaceDatabases.Settings(
                                env.getProperty("mvm.tenancy.pool-size", Integer.class, 3),
                                env.getProperty("mvm.tenancy.max-connections", Integer.class, 20),
                                env.getProperty("mvm.tenancy.max-pools", Integer.class, 50),
                                env.getProperty("mvm.tenancy.connection-wait", java.time.Duration.class, java.time.Duration.ofSeconds(2)),
                                env.getProperty("mvm.tenancy.pool-unused-after", java.time.Duration.class, java.time.Duration.ofMinutes(5)));
                        return new com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource(
                                new com.multivendor.marketplace.shared.persistence.tenant.MarketplaceDatabases(hikari, service, settings));
                    }
                    return bean;
                }
            };
        }

        /**
         * Where each marketplace's database is and its login: asked of tenant-service, the password sealed with ML-KEM-1024
         * to this instance (tests replace it with {@link com.multivendor.marketplace.shared.persistence.tenant.DerivedRoutes}).
         */
        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
        com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRoutes marketplaceRoutes(
                com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient directory, Clock clock) {
            return new com.multivendor.marketplace.shared.persistence.tenant.TenantServiceRoutes(directory, clock);
        }

        @Bean
        com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry tenantSchemas(javax.sql.DataSource dataSource, Clock clock,
                com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRoutes routes) {
            if (!(dataSource instanceof com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource routed)) {
                throw new IllegalStateException("The data source is not routed by marketplace");
            }
            routed.databases().useRoutes(routes);
            com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas =
                    new com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry(routed.databases(), clock);
            routed.beforeUse(schemas::ensureCurrent);
            return schemas;
        }

        /**
         * Brings the marketplaces this service holds to its schema version in the background ({@code mvm.migrations.*}:
         * {@code every} PT15M, 0 turns it off; {@code delay} PT5S after start-up; {@code batch} 20; {@code parallel} 2).
         */
        @Bean
        com.multivendor.marketplace.shared.persistence.tenant.MarketplaceMigrations marketplaceMigrations(
                com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas,
                @Value("${mvm.migrations.every:PT15M}") java.time.Duration every,
                @Value("${mvm.migrations.delay:PT5S}") java.time.Duration delay,
                @Value("${mvm.migrations.batch:20}") int batch,
                @Value("${mvm.migrations.parallel:2}") int parallel) {
            return new com.multivendor.marketplace.shared.persistence.tenant.MarketplaceMigrations(schemas, every, delay, batch, parallel);
        }

        /**
         * Runs after Liquibase has created the platform tables, before the service takes traffic: only the super-admin's
         * schema (one, small). Marketplaces are migrated by {@link com.multivendor.marketplace.shared.persistence.tenant.MarketplaceMigrations}
         * and on first use, so start-up time does not grow with their number.
         */
        @Bean
        org.springframework.beans.factory.SmartInitializingSingleton tenantSchemaMigrations(
                com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas,
                com.multivendor.marketplace.shared.kernel.tenant.TenancyProperties properties) {
            return () -> {
                if (properties.allowPlatform()) {
                    schemas.prepare(com.multivendor.marketplace.shared.kernel.tenant.TenantContext.PLATFORM);
                }
            };
        }

        @Bean
        EventHandler tenantCreatedHandler(com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas,
                                          com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient directory,
                                          @Value("${spring.application.name}") String serviceName,
                                          org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.TenantInitializer> initializers) {
            return com.multivendor.marketplace.shared.persistence.tenant.TenantEventHandlers.tenantCreated(schemas, directory, serviceName,
                    initializers.orderedStream().toList());
        }

        @Bean
        EventHandler databasePasswordChangedHandler(javax.sql.DataSource dataSource) {
            if (!(dataSource instanceof com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource routed)) {
                throw new IllegalStateException("The data source is not routed by marketplace");
            }
            return com.multivendor.marketplace.shared.persistence.tenant.TenantEventHandlers.databasePasswordChanged(routed.databases());
        }

        /** {@code mvm.tenancy.catch-up-every}: how often to look for marketplaces this service has not set up (default 5 minutes; 0 turns it off). */
        @Bean
        com.multivendor.marketplace.shared.persistence.tenant.TenantCatchUp tenantCatchUp(
                com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas,
                com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient directory,
                org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.TenantInitializer> initializers,
                @Value("${spring.application.name}") String serviceName,
                @Value("${mvm.tenancy.catch-up-every:PT5M}") java.time.Duration every,
                @Value("${mvm.tenancy.catch-up-delay:PT20S}") java.time.Duration delay) {
            return new com.multivendor.marketplace.shared.persistence.tenant.TenantCatchUp(schemas, directory, initializers.orderedStream().toList(),
                    serviceName, every, delay);
        }

        @Bean
        com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotaCounter(JdbcClient jdbc,
                                                                                 com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements,
                                                                                 Clock clock) {
            return new com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter(jdbc, entitlements, clock);
        }
    }

    /**
     * Background jobs per marketplace (any {@link com.multivendor.marketplace.shared.persistence.job.TenantJob} bean):
     * run on scheduler-service's request, or by the fallback when it is late. Needs {@code public.job_state}.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.tenancy", name = "database-per-marketplace", havingValue = "true")
    @ConditionalOnBean(com.multivendor.marketplace.shared.persistence.job.TenantJob.class)
    @EnableScheduling
    static class JobsConfiguration {

        @Bean
        com.multivendor.marketplace.shared.persistence.job.JobExecutor jobExecutor(List<com.multivendor.marketplace.shared.persistence.job.TenantJob> jobs,
                                                                           com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements,
                                                                           JdbcClient jdbc, Clock clock,
                                                                           com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry schemas) {
            return new com.multivendor.marketplace.shared.persistence.job.JobExecutor(jobs, entitlements, jdbc, clock, schemas);
        }

        @Bean
        com.multivendor.marketplace.shared.persistence.job.InternalJobController internalJobController(
                com.multivendor.marketplace.shared.persistence.job.JobExecutor executor, Clock clock) {
            return new com.multivendor.marketplace.shared.persistence.job.InternalJobController(executor, clock);
        }

        /** {@code mvm.jobs.fallback-after}: how late scheduler-service may be before the service runs a job itself. */
        @Bean
        @ConditionalOnProperty(prefix = "mvm.jobs", name = "fallback-enabled", havingValue = "true", matchIfMissing = true)
        com.multivendor.marketplace.shared.persistence.job.JobFallback jobFallback(com.multivendor.marketplace.shared.persistence.job.JobExecutor executor,
                                                                          com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry tenants, Clock clock,
                                                                          @Value("${mvm.jobs.fallback-after:PT5M}") java.time.Duration grace,
                                                                          @Value("${mvm.jobs.fallback-budget:PT30S}") java.time.Duration budget,
                                                                          @Value("${mvm.jobs.fallback-max-items:500}") int maxItems) {
            return new com.multivendor.marketplace.shared.persistence.job.JobFallback(executor, tenants, clock, grace, budget, maxItems);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.security.core.context.SecurityContextHolder")
    static class SecuredAuditConfiguration {
        @Bean
        AuditTrail auditTrail(JdbcClient jdbcClient, JsonMapper jsonMapper, Clock clock) {
            Supplier<String> actor = com.multivendor.marketplace.shared.kernel.security.CurrentUser::actorOrSystem;
            return new AuditTrail(jdbcClient, jsonMapper, clock, actor);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingClass("org.springframework.security.core.context.SecurityContextHolder")
    static class UnsecuredAuditConfiguration {
        @Bean
        AuditTrail auditTrail(JdbcClient jdbcClient, JsonMapper jsonMapper, Clock clock) {
            return new AuditTrail(jdbcClient, jsonMapper, clock, () -> "system");
        }
    }
}
