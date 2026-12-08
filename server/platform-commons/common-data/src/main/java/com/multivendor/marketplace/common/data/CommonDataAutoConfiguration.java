package com.multivendor.marketplace.common.data;

import com.multivendor.marketplace.common.CommonCoreAutoConfiguration;
import com.multivendor.marketplace.common.client.InternalRestClientFactory;
import com.multivendor.marketplace.common.data.event.EventHandler;
import com.multivendor.marketplace.common.data.event.InboundEventController;
import com.multivendor.marketplace.common.data.event.InboundEventService;
import com.multivendor.marketplace.common.data.event.OutboxProperties;
import com.multivendor.marketplace.common.data.event.OutboxPublisher;
import com.multivendor.marketplace.common.data.event.OutboxRelay;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.multivendor.marketplace.common.data.mybatis.MyBatisDefaults;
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
@AutoConfiguration(after = CommonCoreAutoConfiguration.class,
        beforeName = "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration")
public class CommonDataAutoConfiguration {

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
        OutboxPublisher outboxPublisher(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties, Clock clock) {
            return new OutboxPublisher(jdbc, jsonMapper, properties, clock);
        }

        @Bean
        @ConditionalOnBean(InternalRestClientFactory.class)
        @ConditionalOnProperty(prefix = "mvm.outbox", name = "relay-enabled", havingValue = "true", matchIfMissing = true)
        OutboxRelay outboxRelay(JdbcClient jdbc, JsonMapper jsonMapper, OutboxProperties properties,
                                InternalRestClientFactory clients, PlatformTransactionManager transactionManager, Clock clock) {
            return new OutboxRelay(jdbc, jsonMapper, properties, clients, new TransactionTemplate(transactionManager), clock);
        }
    }

    /** Receiving: active when the service declares at least one {@link EventHandler}. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBean(EventHandler.class)
    @EnableScheduling
    static class InboxConfiguration {

        @Bean
        InboundEventService inboundEventService(JdbcClient jdbc, List<EventHandler> handlers, Clock clock) {
            return new InboundEventService(jdbc, handlers, clock);
        }

        @Bean
        InboundEventController inboundEventController(InboundEventService service) {
            return new InboundEventController(service);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.security.core.context.SecurityContextHolder")
    static class SecuredAuditConfiguration {
        @Bean
        AuditTrail auditTrail(JdbcClient jdbcClient, JsonMapper jsonMapper, Clock clock) {
            Supplier<String> actor = com.multivendor.marketplace.common.security.CurrentUser::actorOrSystem;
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
