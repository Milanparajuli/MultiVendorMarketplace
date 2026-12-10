package com.multivendor.marketplace.transfer.transfer;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Where a transfer is. DISPATCHING and RECEIVING are claimed before inventory-service is called, so a transfer cannot
 * be cancelled or edited while its stock is moving; a refusal puts it back, an unanswered call leaves it there to retry.
 */
public enum TransferStatus {
    /** Being prepared: lines and warehouses can change; no stock has moved. */
    DRAFT,
    DISPATCHING,
    /** The units have left the source warehouse and are not sellable anywhere. */
    IN_TRANSIT,
    RECEIVING,
    /** What arrived is in the destination warehouse; the rest is recorded as damaged or missing. */
    RECEIVED,
    CANCELLED;

    private static final Map<TransferStatus, Set<TransferStatus>> ALLOWED = Map.of(
            DRAFT, EnumSet.of(DISPATCHING, CANCELLED),
            DISPATCHING, EnumSet.of(IN_TRANSIT, DRAFT),
            IN_TRANSIT, EnumSet.of(RECEIVING),
            RECEIVING, EnumSet.of(RECEIVED, IN_TRANSIT),
            RECEIVED, EnumSet.noneOf(TransferStatus.class),
            CANCELLED, EnumSet.noneOf(TransferStatus.class));

    public boolean canMoveTo(TransferStatus target) {
        return ALLOWED.get(this).contains(target);
    }
}
