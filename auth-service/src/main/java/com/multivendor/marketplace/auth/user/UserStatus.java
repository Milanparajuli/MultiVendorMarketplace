package com.multivendor.marketplace.auth.user;

public enum UserStatus {
    ACTIVE,
    /** Cannot sign in or refresh; existing access tokens expire within the access-token lifetime. */
    DISABLED,
    /** Closed by the customer: anonymised and can never sign in again. Kept so orders still point at someone. */
    DELETED
}
