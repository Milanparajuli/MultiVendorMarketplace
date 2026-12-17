package com.multivendor.marketplace.inventory.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Read-only inventory queries. SQL in {@code resources/mapper/InventoryQueryMapper.xml}. */
@Mapper
public interface InventoryQueryMapper {

    List<InventoryRows.StockItemRow> searchItems(@Param("vendorId") UUID vendorId, @Param("pattern") String pattern,
                                                 @Param("lowStockOnly") boolean lowStockOnly, @Param("damagedOnly") boolean damagedOnly, @Param("page") QueryPage page);

    long countItems(@Param("vendorId") UUID vendorId, @Param("pattern") String pattern, @Param("lowStockOnly") boolean lowStockOnly, @Param("damagedOnly") boolean damagedOnly);

    InventoryRows.StockItemRow findItem(@Param("vendorId") UUID vendorId, @Param("variantId") UUID variantId);

    List<InventoryRows.MovementRow> findMovements(@Param("variantId") UUID variantId, @Param("afterAt") Instant afterAt,
                                                  @Param("afterId") UUID afterId, @Param("limit") int limit);

    List<InventoryRows.AvailabilityRow> findAvailability(@Param("ids") Collection<UUID> ids);
}
