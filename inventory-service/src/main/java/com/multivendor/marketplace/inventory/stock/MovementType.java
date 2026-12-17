package com.multivendor.marketplace.inventory.stock;

/** Why stock changed (guide 5.5). */
public enum MovementType {
    /** New units arrived. */
    RESTOCK,
    /** A vendor's correction by a signed amount; needs a reason. */
    ADJUSTMENT,
    /** A physical count replaced the recorded number (guide 5.7); needs a reason. */
    COUNT,
    /** Units found damaged on the shelf; moved out of sellable stock. */
    DAMAGE,
    /** Damaged units thrown away or sent back to the supplier: off the damaged list for good. */
    DAMAGE_DISPOSED,
    /** Damaged units repaired or found fine: sellable again. */
    DAMAGE_REPAIRED,
    /** Units held for an order. */
    RESERVE,
    /** A hold was released: order cancelled before dispatch. */
    RELEASE,
    /** A hold ran out: unpaid prepaid order (guide 5.4). */
    EXPIRE,
    /** Units left the shelf with an order. */
    DISPATCH,
    /** A returned unit inspected as resaleable (guide 5.6). */
    RETURN_RESTOCK,
    /** A returned unit inspected as damaged: recorded, never sold again (guide 5.6). */
    RETURN_DAMAGED,
    /** Units moved from one of the store's warehouses to another; the totals do not change. */
    TRANSFER,
    /** Units left a warehouse on a transfer (transfer-service); not sellable while in transit. Reference: the transfer number. */
    TRANSFER_OUT,
    /** Units of a transfer arrived at its destination; damaged ones are recorded as damaged there. */
    TRANSFER_IN;

    public boolean requiresReason() {
        return this == ADJUSTMENT || this == COUNT || this == DAMAGE || this == DAMAGE_DISPOSED || this == DAMAGE_REPAIRED;
    }
}
