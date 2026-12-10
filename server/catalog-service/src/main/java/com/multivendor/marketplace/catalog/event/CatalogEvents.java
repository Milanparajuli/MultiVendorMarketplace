package com.multivendor.marketplace.catalog.event;

import com.multivendor.marketplace.catalog.product.ProductVariant;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Events published by the catalog. */
@Component
public class CatalogEvents {

    /** inventory-service opens a stock record (all quantities zero) for every new variant. */
    public static final String VARIANT_CREATED = "catalog.variant-created";
    /** For communication-service: the store hears its product was approved, rejected or removed. */
    public static final String PRODUCT_REVIEWED = "catalog.product-reviewed";

    private final OutboxPublisher outbox;

    public CatalogEvents(OutboxPublisher outbox) {
        this.outbox = outbox;
    }

    public void variantCreated(ProductVariant variant) {
        outbox.publish(VARIANT_CREATED, variant.getId(),
                new VariantCreated(variant.getId(), variant.getProductId(), variant.getVendorId(), variant.getSku()));
    }

    /** A simple product is announced like a variant: its own id is the item id inventory keeps stock under. */
    public void simpleProductCreated(com.multivendor.marketplace.catalog.product.Product product) {
        outbox.publish(VARIANT_CREATED, product.getId(),
                new VariantCreated(product.getId(), product.getId(), product.getVendorId(), product.getSku()));
    }

    /** @param decision APPROVED, REJECTED or REMOVED */
    public void productReviewed(UUID productId, UUID vendorId, String title, String decision, String reason) {
        outbox.publish(PRODUCT_REVIEWED, productId, new ProductReviewed(productId, vendorId, title, decision, reason));
    }

    public record ProductReviewed(UUID productId, UUID vendorId, String title, String decision, String reason) {
    }

    public record VariantCreated(UUID variantId, UUID productId, UUID vendorId, String sku) {
    }
}
