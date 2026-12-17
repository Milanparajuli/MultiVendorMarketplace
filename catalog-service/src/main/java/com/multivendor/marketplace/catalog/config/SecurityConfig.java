package com.multivendor.marketplace.catalog.config;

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
                // The shop window: active products of active vendors, and the category tree.
                .requestMatchers(HttpMethod.GET, "/api/v1/products", "/api/v1/products/*", "/api/v1/categories", "/api/v1/catalog/brands", "/api/v1/catalog/brands/*").permitAll()
                // Product reviews (summary and list); writing one needs a signed-in customer who received it.
                .requestMatchers(HttpMethod.GET, "/api/v1/products/*/reviews").permitAll()
                // Discovery: recommendations, questions, sponsored slots; recording views and sponsored clicks.
                .requestMatchers(HttpMethod.GET, "/api/v1/products/*/similar", "/api/v1/products/*/bought-together",
                        "/api/v1/products/*/questions", "/api/v1/catalog/recommendations/*", "/api/v1/catalog/cards",
                        "/api/v1/catalog/sponsored", "/api/v1/files/*/*/*").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/products/*/views", "/api/v1/catalog/sponsored/*/click").permitAll());
    }
}
