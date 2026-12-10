package com.multivendor.marketplace.payment.provider;

import java.util.UUID;

/**
 * A marketplace's decrypted merchant credentials, held only for the duration of one provider call.
 *
 * @param merchantCode eSewa product code; null for Khalti
 * @param secret       eSewa HMAC secret or Khalti live secret key; never logged or returned
 */
public record Credentials(UUID id, PaymentProvider provider, ProviderEnvironment environment, String merchantCode, String secret) {

    @Override
    public String toString() {
        return "Credentials[id=" + id + ", provider=" + provider + ", environment=" + environment + ", merchantCode=" + merchantCode
                + ", secret=****]";
    }
}
