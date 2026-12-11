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
    /** For communication-service: customers who asked are told a sold-out item is back. */
    public static final String BACK_IN_STOCK = "catalog.back-in-stock";
    /** For communication-service: a customer asked the store a question about a product. */
    public static final String QUESTION_ASKED = "catalog.question-asked";
    /** For communication-service: the store answered a customer's question. */
    public static final String QUESTION_ANSWERED = "catalog.question-answered";
    /** For finance-service: the store's sponsored placement was approved; its fee is charged to the next settlement. */
    public static final String SPONSORSHIP_APPROVED = "catalog.sponsorship-approved";
    /** For inventory-service: opening stock from a bulk import, per warehouse code. */
    public static final String STOCK_IMPORTED = "catalog.stock-imported";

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

    public void backInStock(BackInStockProduct product, UUID variantId, java.util.List<UUID> customerIds) {
        outbox.publish(BACK_IN_STOCK, variantId, new BackInStock(product.id(), product.slug(), product.title(), product.variant(),
                variantId, customerIds));
    }

    public void questionAsked(QuestionAsked e) {
        outbox.publish(QUESTION_ASKED, e.questionId(), e);
    }

    public void questionAnswered(QuestionAnswered e) {
        outbox.publish(QUESTION_ANSWERED, e.questionId(), e);
    }

    public void sponsorshipApproved(SponsorshipApproved e) {
        outbox.publish(SPONSORSHIP_APPROVED, e.sponsorshipId(), e);
    }

    public void stockImported(StockImported e) {
        outbox.publish(STOCK_IMPORTED, e.importId(), e);
    }

    public record BackInStockProduct(UUID id, String slug, String title, String variant) {
    }

    public record BackInStock(UUID productId, String slug, String title, String variant, UUID variantId, java.util.List<UUID> customerIds) {
    }

    public record QuestionAsked(UUID questionId, UUID productId, UUID vendorId, String slug, String title, String question) {
    }

    public record QuestionAnswered(UUID questionId, UUID productId, UUID customerId, String slug, String title) {
    }

    public record SponsorshipApproved(UUID sponsorshipId, UUID vendorId, String vendorName, UUID productId, String title, int days,
                                      java.math.BigDecimal fee, java.math.BigDecimal vat, java.time.Instant startsAt,
                                      java.time.Instant endsAt, java.time.Instant approvedAt) {
    }

    /** quantity per warehouse code ("MAIN" is the store's main warehouse) for each imported item. */
    public record StockImported(UUID importId, UUID vendorId, String actor, java.util.List<StockLine> lines) {
    }

    public record StockLine(UUID variantId, String warehouseCode, int quantity) {
    }
}
