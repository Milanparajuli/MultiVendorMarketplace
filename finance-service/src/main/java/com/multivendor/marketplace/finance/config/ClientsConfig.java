package com.multivendor.marketplace.finance.config;

import com.multivendor.marketplace.finance.client.AccountingClient;
import com.multivendor.marketplace.finance.client.VendorPayoutClient;
import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FinanceProperties.class)
public class ClientsConfig {

    @Bean
    VendorPayoutClient vendorPayoutClient(InternalRestClientFactory clients, FinanceProperties properties) {
        return clients.createClient(properties.vendorUrl(), VendorPayoutClient.class);
    }

    @Bean
    AccountingClient accountingClient(InternalRestClientFactory clients, FinanceProperties properties) {
        return clients.createClient(properties.accountingUrl(), AccountingClient.class);
    }
}
