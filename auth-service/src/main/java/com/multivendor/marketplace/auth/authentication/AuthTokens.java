package com.multivendor.marketplace.auth.authentication;

import com.multivendor.marketplace.auth.user.User;

/** What a successful sign-in, registration or refresh produces. */
public record AuthTokens(String accessToken, long accessExpiresIn, String refreshToken, long refreshExpiresIn, User user) implements SignInResult {

    @Override
    public String toString() {
        return "AuthTokens[user=" + user.getId() + "]";
    }
}
