package com.multivendor.marketplace.catalog.query;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.function.Function;

/** Read side of the catalog (MyBatis). */
@Service
@RequiredArgsConstructor
public class ProductQueryService {

    private final ProductQueryMapper mapper;
    private final com.multivendor.marketplace.catalog.commission.CommissionBounds commissionBounds;
    private final java.time.Clock clock;

    @Transactional(readOnly = true)
    public CursorPage<CatalogRows.ProductCardRow> browse(ProductQueryMapper.BrowseFilter filter, String sort, String cursor, int size) {
        ProductCursor after = ProductCursor.decode(cursor, sort);
        boolean relevance = ProductCursor.RELEVANCE.equals(sort);
        int offset = relevance && after != null ? after.offset() : 0;
        // One extra row tells whether another slice exists, without counting.
        List<CatalogRows.ProductCardRow> rows = mapper.browse(filter, sort,
                after == null ? null : after.at(), after == null ? null : after.price(), relevance || after == null ? null : after.id(),
                offset, size + 1);
        boolean hasMore = rows.size() > size && (!relevance || offset + size < ProductCursor.MAX_OFFSET);
        List<CatalogRows.ProductCardRow> slice = rows.size() > size ? rows.subList(0, size) : rows;
        return new CursorPage<>(List.copyOf(slice), hasMore ? ProductCursor.encode(sort, slice.getLast(), offset + size) : null, hasMore);
    }

    @Transactional(readOnly = true)
    public PublicProduct publicProduct(String slug) {
        CatalogRows.PublicProductRow product = mapper.findPublicProduct(slug);
        if (product == null) {
            throw new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND);
        }
        return new PublicProduct(product, mapper.findImages(product.id()), mapper.findSpecifications(product.id()),
                mapper.findPublicVariants(product.id()));
    }

    @Transactional(readOnly = true)
    public <D> PageResponse<D> search(ProductQueryMapper.BackOfficeFilter filter, QueryPage page,
                                      Function<CatalogRows.ProductSummaryRow, D> toDto) {
        return page.toResponse(mapper.searchProducts(filter, page), mapper.countProducts(filter), toDto);
    }

    @Transactional(readOnly = true)
    public List<CatalogRows.VariantSnapshotRow> variantSnapshots(Collection<java.util.UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        // A rate set before the super-admin narrowed the marketplace's range is brought inside it.
        return mapper.findVariantSnapshots(ids, clock.instant()).stream().map(r -> new CatalogRows.VariantSnapshotRow(r.variantId(), r.productId(),
                r.vendorId(), r.vendorName(), r.sku(), r.productTitle(), r.variantName(), r.price(), r.imageUrl(), r.categoryId(),
                commissionBounds.clamp(r.commissionRateBps()), r.returnWindowDays(), r.sellable(), r.categoryPath())).toList();
    }

    public record PublicProduct(CatalogRows.PublicProductRow product, List<String> images,
                                List<CatalogRows.SpecificationRow> specifications, List<CatalogRows.PublicVariantRow> variants) {
    }
}
