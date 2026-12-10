package com.multivendor.marketplace.tenant.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;
import java.util.Set;

/**
 * {@code mvm.tenant.*}.
 *
 * @param services       services that hold per-tenant data; a new tenant becomes ACTIVE once all have prepared it
 * @param reservedSlugs  subdomains that can never be a marketplace (www, admin, api, ...)
 */
@Validated
@ConfigurationProperties("mvm.tenant")
public record TenancyAdminProperties(@NotEmpty List<String> services, @NotEmpty Set<String> reservedSlugs) {
}
