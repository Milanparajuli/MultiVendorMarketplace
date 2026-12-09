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

    @Transactional(readOnly = true)
    public CursorPage<CatalogRows.ProductCardRow> browse(ProductQueryMapper.BrowseFilter filter, String sort, String cursor, int size) {
        ProductCursor after = ProductCursor.decode(cursor, sort);
        // One extra row tells whether another slice exists, without counting.
        List<CatalogRows.ProductCardRow> rows = mapper.browse(filter, sort,
                after == null ? null : after.at(), after == null ? null : after.price(), after == null ? null : after.id(), size + 1);
        boolean hasMore = rows.size() > size;
        List<CatalogRows.ProductCardRow> slice = hasMore ? rows.subList(0, size) : rows;
        return new CursorPage<>(List.copyOf(slice), hasMore ? ProductCursor.encode(sort, slice.getLast()) : null, hasMore);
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
        return ids.isEmpty() ? List.of() : mapper.findVariantSnapshots(ids);
    }

    public record PublicProduct(CatalogRows.PublicProductRow product, List<String> images,
                                List<CatalogRows.SpecificationRow> specifications, List<CatalogRows.PublicVariantRow> variants) {
    }
}
