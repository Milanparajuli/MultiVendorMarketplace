package com.multivendor.marketplace.transfer.query;

import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.transfer.query.TransferRows.StatusHistoryRow;
import com.multivendor.marketplace.transfer.query.TransferRows.TransferSummaryRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

/** Read-only queries returning flat records. SQL in {@code resources/mapper/TransferQueryMapper.xml}. */
@Mapper
public interface TransferQueryMapper {

    /** status, warehouseId (either end) and number (substring, already escaped) are optional filters. */
    List<TransferSummaryRow> search(@Param("vendorId") UUID vendorId, @Param("status") String status,
                                    @Param("warehouseId") UUID warehouseId, @Param("number") String number,
                                    @Param("page") QueryPage page);

    long count(@Param("vendorId") UUID vendorId, @Param("status") String status, @Param("warehouseId") UUID warehouseId,
               @Param("number") String number);

    List<StatusHistoryRow> history(@Param("transferId") UUID transferId);
}
