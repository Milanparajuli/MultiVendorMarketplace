package com.multivendor.marketplace.transfer.query;

import java.time.Instant;
import java.util.UUID;

/** Flat rows returned by {@link TransferQueryMapper}. */
public final class TransferRows {

    private TransferRows() {
    }

    /** One transfer in a list: lines and units sent, and (once received) units received, damaged and missing. */
    public record TransferSummaryRow(UUID id, String number, String status, UUID fromWarehouseId, String fromWarehouseName,
                                     String fromWarehouseCode, UUID toWarehouseId, String toWarehouseName, String toWarehouseCode,
                                     int lineCount, int units, Integer received, Integer damaged, String note, Instant createdAt,
                                     Instant dispatchedAt, Instant receivedAt) {
    }

    public record StatusHistoryRow(String fromStatus, String toStatus, String actor, String note, Instant createdAt) {
    }
}
