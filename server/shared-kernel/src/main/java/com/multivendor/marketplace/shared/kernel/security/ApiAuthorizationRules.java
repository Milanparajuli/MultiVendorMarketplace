package com.multivendor.marketplace.shared.kernel.security;

import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;

/**
 * A service's own URL rules, typically its public endpoints. They are applied before the platform defaults
 * ({@code /internal/**} needs a service token, everything else needs a user token).
 */
@FunctionalInterface
public interface ApiAuthorizationRules {

    void configure(AuthorizeHttpRequestsConfigurer<?>.AuthorizationManagerRequestMatcherRegistry registry);

    static ApiAuthorizationRules none() {
        return registry -> {
        };
    }
}
