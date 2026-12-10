package com.multivendor.marketplace.shared.kernel.tenant;

/** Life cycle of a marketplace. */
public enum TenantStatus {
    /** Created; services are preparing its data. Not usable yet. */
    PROVISIONING,
    ACTIVE,
    /** Subscription unpaid: everything can be read, nothing changed. */
    OVERDUE,
    /** Stopped by the super-admin. Nothing is reachable. */
    SUSPENDED,
    /** Closed for good. Data kept for the retention period. */
    TERMINATED
}
