package com.multivendor.marketplace.shared.kernel;

import com.multivendor.marketplace.shared.kernel.api.ApiMessages;
import com.multivendor.marketplace.shared.kernel.docs.ApiDocsConfiguration;
import com.multivendor.marketplace.shared.kernel.docs.ErrorCodeRegistry;
import com.multivendor.marketplace.shared.kernel.client.InternalClientProperties;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.kernel.vendor.VendorDirectoryClient;
import com.multivendor.marketplace.shared.kernel.client.InternalRestClientFactory;
import com.multivendor.marketplace.shared.kernel.client.ServiceTokenProvider;
import com.multivendor.marketplace.shared.kernel.error.ApiErrorController;
import com.multivendor.marketplace.shared.kernel.error.GlobalExceptionHandler;
import com.multivendor.marketplace.shared.kernel.security.ApiSecurity;
import com.multivendor.marketplace.shared.kernel.security.PlatformJwtAuthenticationConverter;
import com.multivendor.marketplace.shared.kernel.security.PlatformJwtValidators;
import com.multivendor.marketplace.shared.kernel.security.PlatformSecurityProperties;
import com.multivendor.marketplace.shared.kernel.security.RestAccessDeniedHandler;
import com.multivendor.marketplace.shared.kernel.security.RestAuthenticationEntryPoint;
import com.multivendor.marketplace.shared.kernel.security.SecurityExceptionHandler;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import com.multivendor.marketplace.shared.kernel.web.RequestSizeLimitFilter;
import com.multivendor.marketplace.shared.kernel.web.TraceIdFilter;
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
public class SharedKernelAutoConfiguration {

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
            @Value("${mvm.http.max-request-size:1MB}") DataSize maxRequestSize,
            @Value("${mvm.http.max-upload-size:${mvm.http.max-request-size:1MB}}") DataSize maxUploadSize, ApiResponseWriter writer) {
        FilterRegistrationBean<RequestSizeLimitFilter> registration =
                new FilterRegistrationBean<>(new RequestSizeLimitFilter(maxRequestSize.toBytes(), maxUploadSize.toBytes(), writer));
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
                                RestAuthenticationEntryPoint entryPoint, RestAccessDeniedHandler deniedHandler,
                                ObjectProvider<com.multivendor.marketplace.shared.kernel.tenant.TenantFilter> tenantFilter) {
            ApiSecurity security = new ApiSecurity(jwtDecoder, converter, entryPoint, deniedHandler);
            tenantFilter.ifAvailable(security::setTenantFilter);
            return security;
        }
    }

    /**
     * Marketplace tenancy ({@code mvm.tenancy.enabled=true}): every request is bound to one tenant, checked
     * against the tenant's status, and endpoints marked {@code @RequiresFeature} are checked against its plan.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "mvm.tenancy", name = "enabled", havingValue = "true")
    @EnableConfigurationProperties(com.multivendor.marketplace.shared.kernel.tenant.TenancyProperties.class)
    static class TenancyConfiguration {

        @Bean
        @ConditionalOnMissingBean
        com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient tenantDirectoryClient(
                InternalRestClientFactory clients, com.multivendor.marketplace.shared.kernel.tenant.TenancyProperties properties) {
            if (!StringUtils.hasText(properties.tenantUrl())) {
                throw new IllegalStateException("mvm.tenancy.tenant-url must be set");
            }
            return clients.createClient(properties.tenantUrl(), com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.class);
        }

        @Bean
        com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements tenantEntitlements(
                com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient directory,
                com.multivendor.marketplace.shared.kernel.tenant.TenancyProperties properties, Clock clock) {
            return new com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements(directory, properties.maxAge(), clock);
        }

        @Bean
        com.multivendor.marketplace.shared.kernel.tenant.TenantFilter tenantFilter(
                com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements,
                com.multivendor.marketplace.shared.kernel.tenant.TenancyProperties properties, ApiResponseWriter writer) {
            return new com.multivendor.marketplace.shared.kernel.tenant.TenantFilter(entitlements, properties, writer);
        }

        /** The filter runs inside the security chain only; keep Boot from also adding it to the servlet chain. */
        @Bean
        FilterRegistrationBean<com.multivendor.marketplace.shared.kernel.tenant.TenantFilter> tenantFilterRegistration(
                com.multivendor.marketplace.shared.kernel.tenant.TenantFilter filter) {
            FilterRegistrationBean<com.multivendor.marketplace.shared.kernel.tenant.TenantFilter> registration = new FilterRegistrationBean<>(filter);
            registration.setEnabled(false);
            return registration;
        }

        @Bean
        org.springframework.web.servlet.config.annotation.WebMvcConfigurer requiresFeatureConfigurer(
                com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements entitlements) {
            var interceptor = new com.multivendor.marketplace.shared.kernel.tenant.RequiresFeatureInterceptor(entitlements);
            return new org.springframework.web.servlet.config.annotation.WebMvcConfigurer() {
                @Override
                public void addInterceptors(org.springframework.web.servlet.config.annotation.InterceptorRegistry registry) {
                    registry.addInterceptor(interceptor);
                }
            };
        }

        @Bean
        ErrorCodeRegistry tenantErrorCodes() {
            return ErrorCodeRegistry.of(com.multivendor.marketplace.shared.kernel.tenant.TenantErrorCode.values());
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

        private static java.util.List<com.multivendor.marketplace.shared.kernel.error.ErrorCode> codes(ObjectProvider<ErrorCodeRegistry> registries) {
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
