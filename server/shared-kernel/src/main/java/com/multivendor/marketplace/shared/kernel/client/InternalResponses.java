package com.multivendor.marketplace.shared.kernel.client;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;

/** Unwraps the standard envelope returned by another service. */
public final class InternalResponses {

    private InternalResponses() {
    }

    /** The payload of a successful response; an empty or unsuccessful one is an upstream failure. */
    public static <T> T data(ApiResponse<T> response) {
        if (response == null || !response.status() || response.data() == null) {
            throw new BusinessException(CommonErrorCode.UPSTREAM_ERROR);
        }
        return response.data();
    }
}
