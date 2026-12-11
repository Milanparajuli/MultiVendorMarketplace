package com.multivendor.marketplace.order.config;

import com.multivendor.marketplace.shared.kernel.security.ApiSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Everything needs a signed-in user (/api/**) or a service token (/internal/**) unless listed here.
 * Add public endpoints explicitly, e.g. registry.requestMatchers(HttpMethod.GET, "/api/v1/things").permitAll();
 * and mark them in Swagger with @SecurityRequirements on the controller method.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, ApiSecurity apiSecurity) throws Exception {
        return apiSecurity.build(http, registry -> registry
                .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/cart/guest-quote").permitAll()
                .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/offers").permitAll());
    }
}
