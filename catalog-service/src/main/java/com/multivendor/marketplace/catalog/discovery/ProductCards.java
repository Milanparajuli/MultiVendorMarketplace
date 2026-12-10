package com.multivendor.marketplace.catalog.discovery;

import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.query.ProductQueryMapper;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Product cards for a ranked list of ids: keeps the rank, drops products no longer in the shop window. */
@Component
public class ProductCards {

    private final ProductQueryMapper products;

    public ProductCards(ProductQueryMapper products) {
        this.products = products;
    }

    public List<ProductCardRow> inOrder(Collection<UUID> ranked) {
        if (ranked.isEmpty()) {
            return List.of();
        }
        Map<UUID, ProductCardRow> byId = products.cardsByIds(ranked).stream()
                .collect(Collectors.toMap(ProductCardRow::id, Function.identity()));
        List<ProductCardRow> out = new ArrayList<>(ranked.size());
        for (UUID id : ranked) {
            ProductCardRow card = byId.get(id);
            if (card != null) {
                out.add(card);
            }
        }
        return out;
    }
}
