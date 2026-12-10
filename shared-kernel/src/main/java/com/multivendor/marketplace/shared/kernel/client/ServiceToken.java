package com.multivendor.marketplace.shared.kernel.client;

/** A service access token as returned by the auth service. */
public record ServiceToken(String accessToken, String tokenType, long expiresIn) {

    @Override
    public String toString() {
        return "ServiceToken[tokenType=" + tokenType + ", expiresIn=" + expiresIn + "]";
    }
}
