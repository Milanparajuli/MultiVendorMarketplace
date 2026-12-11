package com.multivendor.marketplace.auth.authentication;

/** What the password step gives: a session, or (two-step sign-in on) a challenge to answer with a code. */
public sealed interface SignInResult permits AuthTokens, SignInResult.CodeNeeded {

    /** @param challengeToken send back with the code within {@code expiresIn} seconds */
    record CodeNeeded(String challengeToken, long expiresIn) implements SignInResult {
        @Override
        public String toString() {
            return "CodeNeeded[]";
        }
    }
}
