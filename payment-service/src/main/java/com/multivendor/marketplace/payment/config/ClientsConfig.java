package com.multivendor.marketplace.payment.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.payment.client.OrderClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class ClientsConfig {

    @Bean
    OrderClient orderClient(InternalRestClientFactory clients, PaymentProperties properties) {
        return clients.createClient(properties.orderUrl(), OrderClient.class);
    }
}
