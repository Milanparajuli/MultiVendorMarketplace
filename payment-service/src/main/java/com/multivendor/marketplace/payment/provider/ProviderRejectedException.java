package com.multivendor.marketplace.payment.provider;

/**
 * The provider answered but refused the request (e.g. invalid merchant key, amount out of range). Retrying the
 * same request will not help; the marketplace's configuration usually needs attention.
 */
public class ProviderRejectedException extends RuntimeException {

    private final int status;

    public ProviderRejectedException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
