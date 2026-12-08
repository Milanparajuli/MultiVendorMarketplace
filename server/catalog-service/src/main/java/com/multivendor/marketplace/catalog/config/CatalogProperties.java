package com.multivendor.marketplace.catalog.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;
import java.util.Locale;

/**
 * @param minImages         images a product needs before it can be submitted (guide 4.2: at least three)
 * @param allowedImageHosts hosts product images may be served from; empty allows any HTTPS host. Restricting
 *                          this to the marketplace's own media host keeps tracking pixels and hot-linked
 *                          content out of listings.
 */
@Validated
@ConfigurationProperties("mvm.catalog")
public record CatalogProperties(@Min(1) @Max(10) int minImages, List<String> allowedImageHosts) {

    public CatalogProperties {
        minImages = minImages == 0 ? 3 : minImages;
        allowedImageHosts = allowedImageHosts == null ? List.of()
                : allowedImageHosts.stream().map(h -> h.toLowerCase(Locale.ROOT)).toList();
    }
}
