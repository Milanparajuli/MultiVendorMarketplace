package com.multivendor.marketplace.gateway;

import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Configuration(proxyBeanMethods = false)
public class GatewayConfig {

    @Bean
    FilterRegistrationBean<SecurityHeadersFilter> securityHeadersFilter() {
        FilterRegistrationBean<SecurityHeadersFilter> registration = new FilterRegistrationBean<>(new SecurityHeadersFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
        return registration;
    }

    @Bean
    FilterRegistrationBean<CorsFilter> corsFilter(GatewayProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        // Every header the API reads from a browser: payments need Idempotency-Key, sign-in the device headers.
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-Request-Id", TenantResolutionFilter.CLIENT_HEADER,
                "Idempotency-Key", "X-Device-Id", "X-Device-Name", "X-Client-Platform", "X-App-Version"));
        cors.setExposedHeaders(List.of("X-Request-Id", "Retry-After", "Idempotent-Replayed"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(new CorsFilter(source));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 3);
        return registration;
    }

    @Bean
    FilterRegistrationBean<TenantResolutionFilter> tenantResolutionFilter(GatewayProperties properties,
                                                                         com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory clients,
                                                                         ApiResponseWriter writer, Clock clock) {
        var directory = clients.createClient(properties.tenantUrl(), com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.class);
        FilterRegistrationBean<TenantResolutionFilter> registration = new FilterRegistrationBean<>(
                new TenantResolutionFilter(directory, writer, clock, properties.tenantCacheTtl()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return registration;
    }

    @Bean
    FilterRegistrationBean<MarketplaceConcurrencyFilter> marketplaceConcurrencyFilter(GatewayProperties properties, ApiResponseWriter writer) {
        FilterRegistrationBean<MarketplaceConcurrencyFilter> registration = new FilterRegistrationBean<>(
                new MarketplaceConcurrencyFilter(properties.maxRequestsPerMarketplace(), writer));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 6);   // after the marketplace is resolved
        return registration;
    }

    @Bean
    FilterRegistrationBean<AuthRateLimitFilter> authRateLimitFilter(GatewayProperties properties, Clock clock, ApiResponseWriter writer) {
        FilterRegistrationBean<AuthRateLimitFilter> registration = new FilterRegistrationBean<>(
                new AuthRateLimitFilter(properties.authRateLimit(), properties.authRateWindow(), clock, writer));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 4);
        return registration;
    }
}
