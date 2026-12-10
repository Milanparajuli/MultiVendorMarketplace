package com.multivendor.marketplace.scheduler.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.scheduler.client.MarketplaceClient;
import com.multivendor.marketplace.scheduler.client.ServiceJobsClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties(SchedulerProperties.class)
public class ClientsConfig {

    /** One client per job: each waits as long as its job may run, plus a margin for the answer to arrive. */
    @Bean
    JobClients jobClients(InternalRestClientFactory clients, SchedulerProperties properties) {
        Map<String, ServiceJobsClient> byJob = new TreeMap<>();
        properties.jobs().forEach((key, job) -> byJob.put(key, clients.createClient(properties.services().get(job.service()),
                ServiceJobsClient.class, job.timeout().plus(Duration.ofSeconds(15)))));
        Map<String, ServiceJobsClient> byService = new TreeMap<>();
        properties.services().forEach((service, url) -> byService.put(service, clients.createClient(url, ServiceJobsClient.class)));
        return new JobClients(byJob, byService);
    }

    @Bean
    MarketplaceClient marketplaceClient(InternalRestClientFactory clients, @Value("${mvm.tenancy.tenant-url}") String tenantUrl) {
        return clients.createClient(tenantUrl, MarketplaceClient.class);
    }

    /** @param byJob for runs (long timeouts); byService for quick calls such as pausing */
    public record JobClients(Map<String, ServiceJobsClient> byJob, Map<String, ServiceJobsClient> byService) {
    }
}
