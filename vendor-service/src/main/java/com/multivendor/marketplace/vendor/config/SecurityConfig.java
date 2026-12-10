package com.multivendor.marketplace.vendor.config;

import com.multivendor.marketplace.shared.kernel.security.ApiSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, ApiSecurity apiSecurity) throws Exception {
        return apiSecurity.build(http, registry -> registry
                // Public store pages show active vendors only.
                .requestMatchers(HttpMethod.GET, "/api/v1/stores", "/api/v1/stores/*").permitAll()
                // The page an invitation link opens shows the store before the person signs in.
                .requestMatchers(HttpMethod.POST, "/api/v1/vendor-invitations/preview").permitAll());
    }
}
