package com.multivendor.marketplace.order.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.order.client.CatalogClient;
import com.multivendor.marketplace.order.client.InventoryClient;
import com.multivendor.marketplace.order.client.PaymentClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class ClientsConfig {

    @Bean
    CatalogClient catalogClient(InternalRestClientFactory clients, OrderProperties properties) {
        return clients.createClient(properties.catalogUrl(), CatalogClient.class);
    }

    @Bean
    InventoryClient inventoryClient(InternalRestClientFactory clients, OrderProperties properties) {
        return clients.createClient(properties.inventoryUrl(), InventoryClient.class);
    }

    @Bean
    PaymentClient paymentClient(InternalRestClientFactory clients, OrderProperties properties) {
        return clients.createClient(properties.paymentUrl(), PaymentClient.class);
    }
}
