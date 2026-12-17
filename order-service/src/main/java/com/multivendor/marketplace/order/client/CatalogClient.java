package com.multivendor.marketplace.order.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** catalog-service's checkout API (scope catalog.read). */
@HttpExchange("/internal/v1/variants")
public interface CatalogClient {

    @GetExchange
    ApiResponse<List<VariantSnapshot>> snapshots(@RequestParam("ids") Collection<UUID> ids);

    /** {@code sellable}: the product is approved and visible, the variant active and the vendor active. */
    record VariantSnapshot(UUID variantId, UUID productId, UUID vendorId, String vendorName, String sku, String productTitle,
                           String variantName, BigDecimal price, String imageUrl, UUID categoryId, int commissionRateBps,
                           int returnWindowDays, boolean sellable, String categoryPath) {
    }
}
