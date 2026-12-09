package com.multivendor.marketplace.shared.kernel.security;

/** Names and values shared by the token issuer (auth service) and every resource server. */
public final class TokenClaims {

    public static final String TOKEN_TYPE = "token_type";
    public static final String ROLES = "roles";
    public static final String SCOPE = "scope";

    public static final String TYPE_USER = "user";
    public static final String TYPE_SERVICE = "service";

    /** Authority held by every request made with a user access token. */
    public static final String AUTHORITY_USER = "TOKEN_USER";
    /** Authority held by every request made with a service (machine-to-machine) token. */
    public static final String AUTHORITY_SERVICE = "TOKEN_SERVICE";

    /** Scope a service token needs to call {@code /internal/**} endpoints. */
    public static final String SCOPE_INTERNAL = "internal";

    private TokenClaims() {
    }
}
