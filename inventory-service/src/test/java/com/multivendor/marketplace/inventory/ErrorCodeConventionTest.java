package com.multivendor.marketplace.inventory;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCodeRules;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

/** Wording and uniqueness rules for every error this service can return (see ApiMessages). */
class ErrorCodeConventionTest {

    @Test
    void errorCodesFollowThePlatformConventions() {
        ErrorCodeRules.verify(Stream.of(CommonErrorCode.values(), VendorAccessErrorCode.values(), InventoryErrorCode.values())
                .flatMap(Stream::of).toArray(ErrorCode[]::new));
    }
}
