package com.multivendor.marketplace.inventory.query;

import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.Cursors;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Read side of inventory (MyBatis). Callers check vendor access first. */
@Service
@RequiredArgsConstructor
public class InventoryQueryService {

    private final InventoryQueryMapper mapper;

    @Transactional(readOnly = true)
    public PageResponse<InventoryRows.StockItemRow> items(UUID vendorId, String pattern, boolean lowStockOnly, boolean damagedOnly, QueryPage page) {
        return page.toResponse(mapper.searchItems(vendorId, pattern, lowStockOnly, damagedOnly, page),
                mapper.countItems(vendorId, pattern, lowStockOnly, damagedOnly), row -> row);
    }

    @Transactional(readOnly = true)
    public InventoryRows.StockItemRow item(UUID vendorId, UUID variantId) {
        InventoryRows.StockItemRow row = mapper.findItem(vendorId, variantId);
        if (row == null) {
            throw new BusinessException(InventoryErrorCode.STOCK_ITEM_NOT_FOUND);
        }
        return row;
    }

    /** Movement history, newest first, keyset-paginated. */
    @Transactional(readOnly = true)
    public CursorPage<InventoryRows.MovementRow> movements(UUID vendorId, UUID variantId, String cursor, int size) {
        item(vendorId, variantId);
        Cursors.Position after = Cursors.decode(cursor);
        List<InventoryRows.MovementRow> rows = mapper.findMovements(variantId, after == null ? null : after.at(),
                after == null ? null : after.id(), size + 1);
        boolean hasMore = rows.size() > size;
        List<InventoryRows.MovementRow> slice = hasMore ? rows.subList(0, size) : rows;
        return new CursorPage<>(List.copyOf(slice), hasMore ? Cursors.encode(slice.getLast().createdAt(), slice.getLast().id()) : null, hasMore);
    }

    @Transactional(readOnly = true)
    public List<InventoryRows.AvailabilityRow> availability(Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : mapper.findAvailability(ids);
    }
}
