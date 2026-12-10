package com.multivendor.marketplace.transfer.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.transfer.client.InventoryClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClientsConfig {

    @Bean
    InventoryClient inventoryClient(InternalRestClientFactory clients, TransferProperties properties) {
        return clients.createClient(properties.inventoryUrl(), InventoryClient.class);
    }
}
