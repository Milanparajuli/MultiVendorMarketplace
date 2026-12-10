package com.multivendor.marketplace.vendor.config;

import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.vendor.client.InvitationMailApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClientsConfig {

    @Bean
    InvitationMailApi invitationMailApi(InternalRestClientFactory factory, VendorProperties properties) {
        return factory.createClient(properties.communicationUrl(), InvitationMailApi.class);
    }
}
