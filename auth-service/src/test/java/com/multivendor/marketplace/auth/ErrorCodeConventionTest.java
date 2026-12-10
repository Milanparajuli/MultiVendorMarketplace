package com.multivendor.marketplace.auth;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCodeRules;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

/** Wording and uniqueness rules for every error this service can return (see ApiMessages). */
class ErrorCodeConventionTest {

    @Test
    void errorCodesFollowThePlatformConventions() {
        ErrorCodeRules.verify(Stream.concat(Stream.of(CommonErrorCode.values()), Stream.of(AuthErrorCode.values()))
                .toArray(ErrorCode[]::new));
    }
}
