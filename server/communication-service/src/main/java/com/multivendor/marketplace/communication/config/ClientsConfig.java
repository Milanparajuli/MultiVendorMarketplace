package com.multivendor.marketplace.communication.config;

import com.multivendor.marketplace.communication.client.AuthUsersClient;
import com.multivendor.marketplace.communication.client.DevicePushClient;
import com.multivendor.marketplace.communication.client.VendorMembersClient;
import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClientsConfig {

    @Bean
    AuthUsersClient authUsersClient(InternalRestClientFactory clients, CommunicationProperties p) {
        return clients.createClient(p.authUrl(), AuthUsersClient.class);
    }

    @Bean
    VendorMembersClient vendorMembersClient(InternalRestClientFactory clients, CommunicationProperties p) {
        return clients.createClient(p.vendorUrl(), VendorMembersClient.class);
    }

    @Bean
    DevicePushClient devicePushClient(InternalRestClientFactory clients, CommunicationProperties p) {
        return clients.createClient(p.deviceUrl(), DevicePushClient.class);
    }
}
