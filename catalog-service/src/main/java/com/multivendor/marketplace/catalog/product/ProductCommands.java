package com.multivendor.marketplace.catalog.product;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Already validated input for {@link ProductService}. */
public final class ProductCommands {

    private ProductCommands() {
    }

    public record Content(UUID categoryId, String title, String description, List<String> images,
                          List<Specification> specifications, UUID brandId) {
    }

    public record NewVariant(String sku, String name, BigDecimal price) {
    }

    public record VariantChange(String name, BigDecimal price, boolean active) {
    }

    /** A product sold as one item, without variants. */
    public record SimpleItem(String sku, BigDecimal price) {
    }
}
