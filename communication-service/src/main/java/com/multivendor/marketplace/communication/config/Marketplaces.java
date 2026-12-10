package com.multivendor.marketplace.communication.config;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** The current marketplace's name (how emails are signed) and web address (where links point). */
@Component
public class Marketplaces {

    private final TenantEntitlements entitlements;
    private final CommunicationProperties properties;

    public Marketplaces(TenantEntitlements entitlements, CommunicationProperties properties) {
        this.entitlements = entitlements;
        this.properties = properties;
    }

    public String name() {
        return TenantContext.isPlatform() ? properties.platformName() : entitlements.of(TenantContext.requireTenantId()).name();
    }

    /** {@code path} (starting with /) as an absolute address in the current marketplace's web app. */
    public String url(String path) {
        String slug = TenantContext.isPlatform() ? "admin" : entitlements.of(TenantContext.requireTenantId()).slug();
        return properties.appUrl().replace("{slug}", slug) + path;
    }

    public UUID tenantId() {
        return TenantContext.requireTenantId();
    }
}
