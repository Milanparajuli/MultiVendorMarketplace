package com.multivendor.marketplace.catalog.product;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Marketplace moderation (guide 4.2): approve, reject, remove. Moderators never judge their own vendor. */
@Service
public class ModerationService {

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductStatusChangeRepository history;
    private final VendorAccess access;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final com.multivendor.marketplace.catalog.event.CatalogEvents events;

    public ModerationService(ProductRepository products, ProductVariantRepository variants, ProductStatusChangeRepository history,
                             VendorAccess access, AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager,
                             com.multivendor.marketplace.catalog.event.CatalogEvents events) {
        this.events = events;
        this.products = products;
        this.variants = variants;
        this.history = history;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public Product approve(UUID productId) {
        return decide(productId, "PRODUCT_APPROVED", null, (product, moderator, now) -> product.approve(moderator, now));
    }

    public Product reject(UUID productId, String reason) {
        return decide(productId, "PRODUCT_REJECTED", reason, (product, moderator, now) -> product.reject(reason, moderator, now));
    }

    public Product remove(UUID productId, String reason) {
        return decide(productId, "PRODUCT_REMOVED", reason, (product, moderator, now) -> product.remove(reason, moderator, now));
    }

    public ProductService.ProductDetails get(UUID productId) {
        return tx.execute(status -> {
            Product product = find(productId);
            return new ProductService.ProductDetails(product, product.getImages(), product.getSpecifications(),
                    variants.findByProductIdOrderByCreatedAtAsc(productId), history.findByProductIdOrderByCreatedAtAsc(productId));
        });
    }

    private Product decide(UUID productId, String action, String reason, Decision decision) {
        UUID moderator = CurrentUser.require().id();
        UUID vendorId = tx.execute(status -> find(productId).getVendorId());
        access.requireNotMember(vendorId);
        return tx.execute(status -> {
            Product product = find(productId);
            Instant now = clock.instant();
            ProductStatus previous = decision.apply(product, moderator, now);
            history.save(new ProductStatusChange(productId, previous, product.getStatus(), reason, moderator.toString(), now));
            audit.record(action, "PRODUCT", productId, Map.of("from", previous.name(), "reason", reason == null ? "" : reason));
            events.productReviewed(productId, product.getVendorId(), product.getTitle(), action.substring("PRODUCT_".length()), reason);
            return product;
        });
    }

    private Product find(UUID productId) {
        return products.findById(productId).orElseThrow(() -> new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND));
    }

    @FunctionalInterface
    private interface Decision {
        ProductStatus apply(Product product, UUID moderator, Instant now);
    }
}
