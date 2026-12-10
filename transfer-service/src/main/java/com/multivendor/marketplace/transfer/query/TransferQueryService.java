package com.multivendor.marketplace.transfer.query;

import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.shared.persistence.SqlLike;
import com.multivendor.marketplace.transfer.query.TransferRows.StatusHistoryRow;
import com.multivendor.marketplace.transfer.query.TransferRows.TransferSummaryRow;
import com.multivendor.marketplace.transfer.transfer.TransferStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Transfer lists and status history. Callers check access first. */
@Service
public class TransferQueryService {

    private final TransferQueryMapper mapper;

    public TransferQueryService(TransferQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<TransferSummaryRow> search(UUID vendorId, TransferStatus status, UUID warehouseId, String number, QueryPage page) {
        String s = status == null ? null : status.name();
        String n = number == null || number.isBlank() ? null : SqlLike.contains(number.strip());
        return page.toResponse(mapper.search(vendorId, s, warehouseId, n, page), mapper.count(vendorId, s, warehouseId, n), r -> r);
    }

    @Transactional(readOnly = true)
    public List<StatusHistoryRow> history(UUID transferId) {
        return mapper.history(transferId);
    }
}
