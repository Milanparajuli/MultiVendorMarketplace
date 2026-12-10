package com.multivendor.marketplace.catalog.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Read-only catalog queries. SQL in {@code resources/mapper/ProductQueryMapper.xml}. */
@Mapper
public interface ProductQueryMapper {

    /** Shop window, keyset-paginated; see {@link ProductCursor} for the sort keys. */
    List<CatalogRows.ProductCardRow> browse(@Param("f") BrowseFilter filter, @Param("sort") String sort,
                                            @Param("afterAt") Instant afterAt, @Param("afterPrice") BigDecimal afterPrice,
                                            @Param("afterId") UUID afterId, @Param("limit") int limit);

    CatalogRows.PublicProductRow findPublicProduct(@Param("slug") String slug);

    /** Cards of the given products still in the shop window, in no particular order. */
    List<CatalogRows.ProductCardRow> cardsByIds(@Param("ids") Collection<UUID> ids);

    List<CatalogRows.ProductCardRow> wishlist(@Param("customerId") UUID customerId);

    List<CatalogRows.PublicVariantRow> findPublicVariants(@Param("productId") UUID productId);

    List<String> findImages(@Param("productId") UUID productId);

    List<CatalogRows.SpecificationRow> findSpecifications(@Param("productId") UUID productId);

    List<CatalogRows.ProductSummaryRow> searchProducts(@Param("f") BackOfficeFilter filter, @Param("page") QueryPage page);

    long countProducts(@Param("f") BackOfficeFilter filter);

    List<CatalogRows.VariantSnapshotRow> findVariantSnapshots(@Param("ids") Collection<UUID> ids, @Param("now") java.time.Instant now);

    /**
     * @param pattern     escaped LIKE pattern for the title, or null
     * @param minPrice    lowest acceptable starting price, or null
     */
    record BrowseFilter(String pattern, UUID categoryId, UUID vendorId, BigDecimal minPrice, BigDecimal maxPrice,
                        boolean inStockOnly, UUID brandId) {
    }

    record BackOfficeFilter(UUID vendorId, String status, String pattern) {
    }
}
