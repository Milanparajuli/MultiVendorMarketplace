package com.multivendor.marketplace.auth.token;

public enum RevocationReason {
    /** Exchanged for a new token; normal. */
    ROTATED,
    LOGOUT,
    /** A rotated token was presented again: possible theft, whole family revoked. */
    REUSE_DETECTED,
    PASSWORD_CHANGED,
    /** The password was reset with an emailed code. */
    PASSWORD_RESET,
    ACCOUNT_DISABLED,
    ROLES_CHANGED,
    /** The user signed this device out from their device list. */
    DEVICE_SIGNED_OUT,
    /** The customer closed their account. */
    ACCOUNT_DELETED
}
