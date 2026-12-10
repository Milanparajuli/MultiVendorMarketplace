package com.multivendor.marketplace.shared.kernel.docs;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;

import java.util.List;

/**
 * The error codes a service can return, declared once per service as a bean. The API documentation lists them
 * under each HTTP status, so consumers see every code an endpoint can answer with.
 */
public record ErrorCodeRegistry(List<ErrorCode> codes) {

    public ErrorCodeRegistry {
        codes = List.copyOf(codes);
    }

    @SafeVarargs
    public static ErrorCodeRegistry of(ErrorCode[]... groups) {
        return new ErrorCodeRegistry(java.util.Arrays.stream(groups).flatMap(java.util.Arrays::stream).toList());
    }
}
