package com.multivendor.marketplace.shared.kernel.security;

import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

/**
 * Builds the one security filter chain every service uses: stateless bearer-token API, no sessions,
 * no cookies, hardened headers, deny by default. Each service passes its own public URL rules.
 *
 * <p>Order of the URL rules: service rules first, then {@code /internal/**} for service tokens with the
 * {@code internal} scope only, then everything else for user tokens only. Fine-grained role checks are
 * done with {@code @PreAuthorize} on the controllers.
 */
public class ApiSecurity {

    private final JwtDecoder jwtDecoder;
    private final PlatformJwtAuthenticationConverter authenticationConverter;
    private final RestAuthenticationEntryPoint entryPoint;
    private final RestAccessDeniedHandler accessDeniedHandler;

    public ApiSecurity(JwtDecoder jwtDecoder, PlatformJwtAuthenticationConverter authenticationConverter,
                       RestAuthenticationEntryPoint entryPoint, RestAccessDeniedHandler accessDeniedHandler) {
        this.jwtDecoder = jwtDecoder;
        this.authenticationConverter = authenticationConverter;
        this.entryPoint = entryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    private jakarta.servlet.Filter tenantFilter;

    /** Adds the tenant check right after token authentication (when tenancy is enabled). */
    public void setTenantFilter(jakarta.servlet.Filter tenantFilter) {
        this.tenantFilter = tenantFilter;
    }

    public SecurityFilterChain build(HttpSecurity http, ApiAuthorizationRules rules) throws Exception {
        if (tenantFilter != null) {
            http.addFilterAfter(tenantFilter,
                    org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter.class);
        }
        http
                // Bearer tokens only, never cookies, so cross-site request forgery does not apply.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31_536_000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'")))
                .authorizeHttpRequests(registry -> {
                    registry.requestMatchers("/error").permitAll();
                    registry.requestMatchers("/actuator/health", "/actuator/health/**").permitAll();
                    // API descriptions (disabled in production); the internal group is only reachable on the private network.
                    registry.requestMatchers(org.springframework.http.HttpMethod.GET, "/v3/api-docs/public", "/v3/api-docs/internal").permitAll();
                    rules.configure(registry);
                    registry.requestMatchers("/internal/**").access(AuthorizationManagers.allOf(
                            AuthorityAuthorizationManager.hasAuthority(TokenClaims.AUTHORITY_SERVICE),
                            AuthorityAuthorizationManager.hasAuthority("SCOPE_" + TokenClaims.SCOPE_INTERNAL)));
                    registry.anyRequest().hasAuthority(TokenClaims.AUTHORITY_USER);
                })
                .oauth2ResourceServer(o -> o
                        .jwt(jwt -> jwt.decoder(jwtDecoder).jwtAuthenticationConverter(authenticationConverter))
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }
}
