package com.multivendor.marketplace.common;

import com.multivendor.marketplace.common.api.ApiMessages;
import com.multivendor.marketplace.common.docs.ApiDocsConfiguration;
import com.multivendor.marketplace.common.docs.ErrorCodeRegistry;
import com.multivendor.marketplace.common.client.InternalClientProperties;
import com.multivendor.marketplace.common.vendor.VendorAccess;
import com.multivendor.marketplace.common.vendor.VendorDirectoryClient;
import com.multivendor.marketplace.common.client.InternalRestClientFactory;
import com.multivendor.marketplace.common.client.ServiceTokenProvider;
import com.multivendor.marketplace.common.error.ApiErrorController;
import com.multivendor.marketplace.common.error.GlobalExceptionHandler;
import com.multivendor.marketplace.common.security.ApiSecurity;
import com.multivendor.marketplace.common.security.PlatformJwtAuthenticationConverter;
import com.multivendor.marketplace.common.security.PlatformJwtValidators;
import com.multivendor.marketplace.common.security.PlatformSecurityProperties;
import com.multivendor.marketplace.common.security.RestAccessDeniedHandler;
import com.multivendor.marketplace.common.security.RestAuthenticationEntryPoint;
import com.multivendor.marketplace.common.security.SecurityExceptionHandler;
import com.multivendor.marketplace.common.web.ApiResponseWriter;
import com.multivendor.marketplace.common.web.RequestSizeLimitFilter;
import com.multivendor.marketplace.common.web.TraceIdFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;

/** Registers the platform's shared web, error-handling, security and internal-client beans in every service. */
@AutoConfiguration(beforeName = "org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CommonCoreAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** Applies {@code mvm.support.contact-email} to the "unable to proceed" message (see ApiMessages). */
    @Bean
    SupportContactInitializer supportContactInitializer(
            @Value("${mvm.support.contact-email:" + ApiMessages.DEFAULT_SUPPORT_EMAIL + "}") String email) {
        ApiMessages.configureSupportEmail(email);
        return new SupportContactInitializer(email);
    }

    /** Marker bean recording the support address in effect. */
    public record SupportContactInitializer(String email) {
    }

    @Bean
    ApiResponseWriter apiResponseWriter(JsonMapper jsonMapper) {
        return new ApiResponseWriter(jsonMapper);
    }

    @Bean
    FilterRegistrationBean<TraceIdFilter> traceIdFilter() {
        FilterRegistrationBean<TraceIdFilter> registration = new FilterRegistrationBean<>(new TraceIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ERROR);
        return registration;
    }

    @Bean
    FilterRegistrationBean<RequestSizeLimitFilter> requestSizeLimitFilter(
            @Value("${mvm.http.max-request-size:1MB}") DataSize maxRequestSize, ApiResponseWriter writer) {
        FilterRegistrationBean<RequestSizeLimitFilter> registration =
                new FilterRegistrationBean<>(new RequestSizeLimitFilter(maxRequestSize.toBytes(), writer));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.setDispatcherTypes(DispatcherType.REQUEST);
        return registration;
    }

    @Bean
    GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    ApiErrorController apiErrorController() {
        return new ApiErrorController();
    }

    /** Present only in services that are OAuth2 resource servers (every service except the gateway). */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(JwtDecoder.class)
    @EnableMethodSecurity
    @EnableConfigurationProperties(PlatformSecurityProperties.class)
    static class ResourceServerConfiguration {

        @Bean
        @ConditionalOnMissingBean
        JwtDecoder jwtDecoder(PlatformSecurityProperties properties) {
            if (!StringUtils.hasText(properties.jwkSetUri())) {
                throw new IllegalStateException("mvm.security.jwt.jwk-set-uri must be set");
            }
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(properties.jwkSetUri())
                    .jwsAlgorithm(SignatureAlgorithm.RS256)
                    .build();
            decoder.setJwtValidator(PlatformJwtValidators.create(properties));
            return decoder;
        }

        @Bean
        PlatformJwtAuthenticationConverter platformJwtAuthenticationConverter() {
            return new PlatformJwtAuthenticationConverter();
        }

        @Bean
        RestAuthenticationEntryPoint restAuthenticationEntryPoint(ApiResponseWriter writer) {
            return new RestAuthenticationEntryPoint(writer);
        }

        @Bean
        RestAccessDeniedHandler restAccessDeniedHandler(ApiResponseWriter writer) {
            return new RestAccessDeniedHandler(writer);
        }

        @Bean
        SecurityExceptionHandler securityExceptionHandler() {
            return new SecurityExceptionHandler();
        }

        @Bean
        ApiSecurity apiSecurity(JwtDecoder jwtDecoder, PlatformJwtAuthenticationConverter converter,
                                RestAuthenticationEntryPoint entryPoint, RestAccessDeniedHandler deniedHandler) {
            return new ApiSecurity(jwtDecoder, converter, entryPoint, deniedHandler);
        }
    }

    /** Present only in services that call other services (configured with {@code mvm.internal-client.client-id}). */
    /**
     * API documentation: {@code /v3/api-docs/public} and {@code /v3/api-docs/internal}. Turned off in production
     * with {@code springdoc.api-docs.enabled=false}. Services add an {@link ErrorCodeRegistry} bean for their codes.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springdoc.core.models.GroupedOpenApi")
    @ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnProperty(name = "mvm.api-docs.service-groups", havingValue = "true", matchIfMissing = true)
    static class ApiDocsAutoConfiguration {

        @Bean
        org.springdoc.core.models.GroupedOpenApi publicApiDocs(@Value("${spring.application.name}") String name,
                                                               @Value("${mvm.api-docs.server-url:}") String serverUrl,
                                                               ObjectProvider<ErrorCodeRegistry> registries) {
            return ApiDocsConfiguration.group("public", "/api/**", name, serverUrl, codes(registries));
        }

        @Bean
        org.springdoc.core.models.GroupedOpenApi internalApiDocs(@Value("${spring.application.name}") String name,
                                                                 ObjectProvider<ErrorCodeRegistry> registries) {
            return ApiDocsConfiguration.group("internal", "/internal/**", name, null, codes(registries));
        }

        private static java.util.List<com.multivendor.marketplace.common.error.ErrorCode> codes(ObjectProvider<ErrorCodeRegistry> registries) {
            return registries.orderedStream().flatMap(r -> r.codes().stream()).toList();
        }
    }

    /** Vendor membership checks, for services that hold vendor-owned data. Enabled by {@code mvm.vendor-access.vendor-url}. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.vendor-access", name = "vendor-url")
    static class VendorAccessConfiguration {

        @Bean
        VendorAccess vendorAccess(InternalRestClientFactory clients, @Value("${mvm.vendor-access.vendor-url}") String vendorUrl) {
            return new VendorAccess(clients.createClient(vendorUrl, VendorDirectoryClient.class));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.internal-client", name = "client-id")
    @EnableConfigurationProperties(InternalClientProperties.class)
    static class InternalClientConfiguration {

        @Bean
        ServiceTokenProvider serviceTokenProvider(InternalClientProperties properties, Clock clock) {
            RestClient tokenClient = RestClient.builder()
                    .requestFactory(InternalRestClientFactory.requestFactory(properties))
                    .build();
            return new ServiceTokenProvider(tokenClient, properties, clock);
        }

        @Bean
        InternalRestClientFactory internalRestClientFactory(ServiceTokenProvider tokenProvider,
                                                            InternalClientProperties properties, JsonMapper jsonMapper) {
            return new InternalRestClientFactory(tokenProvider, properties, jsonMapper);
        }
    }
}
