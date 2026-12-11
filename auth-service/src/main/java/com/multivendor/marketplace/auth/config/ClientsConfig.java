package com.multivendor.marketplace.auth.config;

import com.multivendor.marketplace.auth.client.CommunicationCodesClient;
import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClientsConfig {

    @Bean
    CommunicationCodesClient communicationCodesClient(InternalRestClientFactory clients, AuthProperties properties) {
        return clients.createClient(properties.communicationUrl(), CommunicationCodesClient.class);
    }

    @Bean
    com.multivendor.marketplace.auth.client.OrderStandingClient orderStandingClient(InternalRestClientFactory clients, AuthProperties properties) {
        return clients.createClient(properties.orderUrl(), com.multivendor.marketplace.auth.client.OrderStandingClient.class);
    }
}
