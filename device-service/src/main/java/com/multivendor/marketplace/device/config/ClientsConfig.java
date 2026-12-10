package com.multivendor.marketplace.device.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.device.client.AuthSessionsClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClientsConfig {

    @Bean
    AuthSessionsClient authSessionsClient(InternalRestClientFactory clients, DeviceProperties properties) {
        return clients.createClient(properties.authUrl(), AuthSessionsClient.class);
    }
}
