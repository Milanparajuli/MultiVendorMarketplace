package com.multivendor.marketplace.catalog.product;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.category.CategoryService;
import com.multivendor.marketplace.catalog.config.CatalogProperties;
import com.multivendor.marketplace.catalog.event.CatalogEvents;
import com.multivendor.marketplace.catalog.moderation.ContentScreen;
import com.multivendor.marketplace.catalog.product.ProductCommands.Content;
import com.multivendor.marketplace.catalog.product.ProductCommands.NewVariant;
import com.multivendor.marketplace.catalog.product.ProductCommands.VariantChange;
import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What a vendor team does with its listings. Each method first asks vendor-service whether the signed-in user
 * may manage this vendor's products (no database transaction is open during that call), then changes the
 * product in one short transaction.
 */
@Service
public class ProductService {

    public static final String PERMISSION = "MANAGE_PRODUCTS";
    public static final String VIEW = "VIEW_PRODUCTS";
    public static final String VIEW_REVIEWS = "VIEW_REVIEWS";
    public static final String REPLY_REVIEWS = "REPLY_REVIEWS";
    public static final int MAX_VARIANTS = 50;
    private static final String SLUG_ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";

    private final ProductRepository products;
    private final ProductVariantRepository variants;
    private final ProductStatusChangeRepository history;
    private final CategoryService categories;
    private final ContentScreen screen;
    private final VendorAccess access;
    private final CatalogEvents events;
    private final CatalogProperties properties;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;
    private final SecureRandom random = new SecureRandom();

    private final com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas;
    private final com.multivendor.marketplace.catalog.brand.Brands brands;

    public ProductService(ProductRepository products, ProductVariantRepository variants, ProductStatusChangeRepository history,
                          CategoryService categories, ContentScreen screen, VendorAccess access, CatalogEvents events,
                          CatalogProperties properties, AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager,
                          com.multivendor.marketplace.shared.persistence.tenant.QuotaCounter quotas,
                          com.multivendor.marketplace.catalog.brand.Brands brands) {
        this.quotas = quotas;
        this.brands = brands;
        this.products = products;
        this.variants = variants;
        this.history = history;
        this.categories = categories;
        this.screen = screen;
        this.access = access;
        this.events = events;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * A new draft: with variants, or (when {@code simple} is given) as one simple item with its own SKU and price.
     * Exactly one of the two.
     */
    public Product create(UUID vendorId, Content content, List<NewVariant> newVariants, ProductCommands.SimpleItem simple) {
        UUID actor = access.requireActive(vendorId, PERMISSION);
        checkImages(content.images());
        if (simple != null && !newVariants.isEmpty()) {
            throw BusinessException.invalidField("variants", "SimpleProduct", "must be empty for a product sold as a single item");
        }
        if (simple == null && newVariants.isEmpty()) {
            throw BusinessException.invalidField("variants", "NotEmpty", "needs at least one variant, or send simple for a single item");
        }
        List<NewVariant> normalized = simple == null ? normalize(newVariants)
                : List.of(new NewVariant(simple.sku().strip().toUpperCase(Locale.ROOT), "", simple.price()));
        return tx.execute(status -> {
            categories.requireListable(content.categoryId());
            if (content.brandId() != null) {
                brands.requireUsable(content.brandId());
            }
            requireUnusedSkus(vendorId, normalized);
            quotas.claim(com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_PRODUCTS);
            Product draft = new Product(vendorId, content.categoryId(), content.title(), uniqueSlug(content.title()),
                    content.description(), content.images(), content.specifications());
            draft.assignBrand(content.brandId());
            if (simple != null) {
                draft.makeSimple(normalized.getFirst().sku(), simple.price());
            }
            Product product = products.save(draft);
            Instant now = clock.instant();
            if (simple != null) {
                events.simpleProductCreated(product);
                history.save(new ProductStatusChange(product.getId(), null, ProductStatus.DRAFT, "Created", actor.toString(), now));
                audit.record("PRODUCT_CREATED", "PRODUCT", product.getId(), Map.of("vendorId", vendorId, "variants", 0));
                return product;
            }
            for (NewVariant v : normalized) {
                ProductVariant variant = variants.save(new ProductVariant(product.getId(), vendorId, v.sku(), v.name(), v.price()));
                events.variantCreated(variant);
            }
            refreshPriceRange(product);
            history.save(new ProductStatusChange(product.getId(), null, ProductStatus.DRAFT, "Created", actor.toString(), now));
            audit.record("PRODUCT_CREATED", "PRODUCT", product.getId(), Map.of("vendorId", vendorId, "variants", normalized.size()));
            return product;
        });
    }

    public Product updateContent(UUID vendorId, UUID productId, Content content, long expectedVersion) {
        UUID actor = access.require(vendorId, PERMISSION);
        checkImages(content.images());
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            requireVersion(product, expectedVersion);
            if (!content.categoryId().equals(product.getCategoryId())) {
                categories.requireListable(content.categoryId());
            }
            if (content.brandId() != null && !content.brandId().equals(product.getBrandId())) {
                brands.requireUsable(content.brandId());
            }
            product.assignBrand(content.brandId());
            Instant now = clock.instant();
            ProductStatus previous = product.editContent(content.categoryId(), content.title(), content.description(),
                    content.images(), content.specifications(), now);
            recordReReview(product, previous, actor, now);
            audit.record("PRODUCT_CONTENT_UPDATED", "PRODUCT", productId, Map.of("backToReview", previous != null));
            return product;
        });
    }

    public ProductVariant addVariant(UUID vendorId, UUID productId, NewVariant newVariant) {
        UUID actor = access.require(vendorId, PERMISSION);
        NewVariant v = normalize(List.of(newVariant)).getFirst();
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            if (!product.hasVariants()) {
                throw new BusinessException(CatalogErrorCode.PRODUCT_HAS_NO_VARIANTS);
            }
            if (variants.countByProductId(productId) >= MAX_VARIANTS) {
                throw new BusinessException(CatalogErrorCode.TOO_MANY_VARIANTS);
            }
            requireUnusedSkus(vendorId, List.of(v));
            Instant now = clock.instant();
            ProductStatus previous = product.structureChanged(now);
            ProductVariant variant = variants.save(new ProductVariant(productId, vendorId, v.sku(), v.name(), v.price()));
            events.variantCreated(variant);
            refreshPriceRange(product);
            recordReReview(product, previous, actor, now);
            audit.record("VARIANT_ADDED", "PRODUCT", productId, Map.of("variantId", variant.getId(), "sku", v.sku()));
            return variant;
        });
    }

    /** Name, price and availability changes take effect immediately and need no new review. */
    public ProductVariant updateVariant(UUID vendorId, UUID productId, UUID variantId, VariantChange change) {
        access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            if (product.getStatus() == ProductStatus.REMOVED) {
                throw new BusinessException(CatalogErrorCode.PRODUCT_NOT_EDITABLE);
            }
            ProductVariant variant = variants.findById(variantId)
                    .filter(found -> found.getProductId().equals(productId))
                    .orElseThrow(() -> new BusinessException(CatalogErrorCode.VARIANT_NOT_FOUND));
            BigDecimal oldPrice = variant.getPrice();
            variant.update(change.name().strip(), change.price(), change.active());
            if (product.getStatus() != ProductStatus.DRAFT && activeVariants(productId).isEmpty()) {
                throw new BusinessException(CatalogErrorCode.LAST_ACTIVE_VARIANT);
            }
            refreshPriceRange(product);
            audit.record("VARIANT_UPDATED", "PRODUCT", productId, Map.of("variantId", variantId,
                    "fromPrice", oldPrice.toPlainString(), "toPrice", change.price().toPlainString(), "active", change.active()));
            return variant;
        });
    }

    /** A simple product's price: takes effect at once and needs no review. Placed orders keep their price. */
    public Product setPrice(UUID vendorId, UUID productId, BigDecimal price) {
        access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            if (product.hasVariants()) {
                throw new BusinessException(CatalogErrorCode.PRODUCT_HAS_VARIANTS);
            }
            if (product.getStatus() == ProductStatus.REMOVED) {
                throw new BusinessException(CatalogErrorCode.PRODUCT_NOT_EDITABLE);
            }
            BigDecimal old = product.getPrice();
            product.setPrice(price);
            audit.record("PRODUCT_PRICE_UPDATED", "PRODUCT", productId, Map.of("fromPrice", old.toPlainString(), "toPrice", price.toPlainString()));
            return product;
        });
    }

    public Product submit(UUID vendorId, UUID productId) {
        UUID actor = access.requireActive(vendorId, PERMISSION);
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            requireComplete(product);
            categories.requireListable(product.getCategoryId());
            screen.check(product);
            Instant now = clock.instant();
            ProductStatus previous = product.submit(now);
            history.save(new ProductStatusChange(productId, previous, ProductStatus.PENDING_APPROVAL, "Submitted for review",
                    actor.toString(), now));
            audit.record("PRODUCT_SUBMITTED", "PRODUCT", productId, Map.of());
            return product;
        });
    }

    public Product hide(UUID vendorId, UUID productId, boolean hidden) {
        UUID actor = access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            ProductStatus previous = hidden ? product.hide() : product.unhide();
            history.save(new ProductStatusChange(productId, previous, product.getStatus(), hidden ? "Hidden by vendor" : "Shown by vendor",
                    actor.toString(), clock.instant()));
            audit.record(hidden ? "PRODUCT_HIDDEN" : "PRODUCT_SHOWN", "PRODUCT", productId, Map.of());
            return product;
        });
    }

    /** Drafts that were never submitted can be deleted outright; everything else stays for the record. */
    public void deleteDraft(UUID vendorId, UUID productId) {
        access.require(vendorId, PERMISSION);
        tx.executeWithoutResult(status -> {
            Product product = find(vendorId, productId);
            if (product.getStatus() != ProductStatus.DRAFT || product.getSubmittedAt() != null) {
                throw new BusinessException(CatalogErrorCode.INVALID_PRODUCT_TRANSITION);
            }
            // Soft delete, variants with their product: hidden everywhere, kept for the record; slug and SKUs free again.
            products.softDelete(productId, clock.instant());
            quotas.release(com.multivendor.marketplace.shared.kernel.tenant.Quota.MAX_PRODUCTS);
            audit.record("PRODUCT_DRAFT_DELETED", "PRODUCT", productId, Map.of("title", product.getTitle()));
        });
    }

    public ProductDetails get(UUID vendorId, UUID productId) {
        access.require(vendorId, VIEW);
        return tx.execute(status -> {
            Product product = find(vendorId, productId);
            return new ProductDetails(product, product.getImages(), product.getSpecifications(),
                    variants.findByProductIdOrderByCreatedAtAsc(productId), history.findByProductIdOrderByCreatedAtAsc(productId));
        });
    }

    /** A product with everything loaded, safe to use after the transaction ends. */
    public record ProductDetails(Product product, List<String> images, List<Specification> specifications,
                                 List<ProductVariant> variants, List<ProductStatusChange> history) {
    }

    private void requireComplete(Product product) {
        List<ApiFieldError> missing = new ArrayList<>();
        if (product.getImages().size() < properties.minImages()) {
            missing.add(new ApiFieldError("images", "MinImages", "needs at least " + properties.minImages() + " images"));
        }
        if (product.hasVariants() && activeVariants(product.getId()).isEmpty()) {
            missing.add(new ApiFieldError("variants", "MinVariants", "needs at least one active variant"));
        }
        if (!missing.isEmpty()) {
            throw new BusinessException(CatalogErrorCode.PRODUCT_INCOMPLETE, CatalogErrorCode.PRODUCT_INCOMPLETE.defaultMessage(), missing);
        }
    }

    private void recordReReview(Product product, ProductStatus previous, UUID actor, Instant now) {
        if (previous != null) {
            history.save(new ProductStatusChange(product.getId(), previous, ProductStatus.PENDING_APPROVAL,
                    "Approved content changed; review required", actor.toString(), now));
        }
    }

    private void refreshPriceRange(Product product) {
        if (!product.hasVariants()) {
            return;
        }
        List<ProductVariant> active = activeVariants(product.getId());
        product.updatePriceRange(
                active.stream().map(ProductVariant::getPrice).min(Comparator.naturalOrder()).orElse(null),
                active.stream().map(ProductVariant::getPrice).max(Comparator.naturalOrder()).orElse(null));
    }

    private List<ProductVariant> activeVariants(UUID productId) {
        variants.flush();
        return variants.findByProductIdOrderByCreatedAtAsc(productId).stream().filter(ProductVariant::isActive).toList();
    }

    /** SKUs are compared upper-case, so "hc-bowl-s" and "HC-BOWL-S" cannot both exist (guide 4.5). */
    private static List<NewVariant> normalize(List<NewVariant> input) {
        if (input.size() > MAX_VARIANTS) {
            throw new BusinessException(CatalogErrorCode.TOO_MANY_VARIANTS);
        }
        Set<String> seen = new HashSet<>();
        List<NewVariant> result = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            NewVariant v = input.get(i);
            String sku = v.sku().strip().toUpperCase(Locale.ROOT);
            if (!seen.add(sku)) {
                throw BusinessException.invalidField("variants[" + i + "].sku", "Duplicate", "is used by another variant in this request");
            }
            result.add(new NewVariant(sku, v.name().strip(), v.price()));
        }
        return result;
    }

    private void requireUnusedSkus(UUID vendorId, List<NewVariant> list) {
        List<String> skus = list.stream().map(NewVariant::sku).toList();
        // SKUs are unique across a store's variants and simple products alike.
        if (variants.existsByVendorIdAndSkuIn(vendorId, skus) || products.existsByVendorIdAndSkuIn(vendorId, skus)) {
            throw new BusinessException(CatalogErrorCode.SKU_ALREADY_USED);
        }
    }

    private void checkImages(List<String> images) {
        if (properties.allowedImageHosts().isEmpty()) {
            return;
        }
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).startsWith("/api/gw/files/")) {
                continue;
            }
            String host = URI.create(images.get(i)).getHost();
            if (host == null || !properties.allowedImageHosts().contains(host.toLowerCase(Locale.ROOT))) {
                throw BusinessException.invalidField("images[" + i + "]", "ImageHost", "must be uploaded to the marketplace's media storage");
            }
        }
    }

    private Product find(UUID vendorId, UUID productId) {
        return products.findByIdAndVendorId(productId, vendorId)
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND));
    }

    private static void requireVersion(Product product, long expectedVersion) {
        if (product.getVersion() != expectedVersion) {
            throw new BusinessException(com.multivendor.marketplace.shared.kernel.error.CommonErrorCode.CONCURRENT_MODIFICATION);
        }
    }

    private String uniqueSlug(String title) {
        String base = Slugs.of(title);
        while (true) {
            StringBuilder suffix = new StringBuilder(6);
            for (int i = 0; i < 6; i++) {
                suffix.append(SLUG_ALPHABET.charAt(random.nextInt(SLUG_ALPHABET.length())));
            }
            String slug = base + "-" + suffix;
            if (!products.existsBySlug(slug)) {
                return slug;
            }
        }
    }
}
