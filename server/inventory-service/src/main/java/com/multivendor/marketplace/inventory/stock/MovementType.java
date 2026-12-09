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
    TRANSFER;

    public boolean requiresReason() {
        return this == ADJUSTMENT || this == COUNT || this == DAMAGE;
    }
}
