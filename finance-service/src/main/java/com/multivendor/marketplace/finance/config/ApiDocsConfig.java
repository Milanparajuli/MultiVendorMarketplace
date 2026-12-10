package com.multivendor.marketplace.finance.config;

import com.multivendor.marketplace.finance.FinanceErrorCode;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode;
import com.multivendor.marketplace.shared.kernel.docs.ErrorCodeRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The error codes this service can return, listed per HTTP status in its API documentation.
 * Add VendorAccessErrorCode.values() here if the service uses VendorAccess.
 */
@Configuration(proxyBeanMethods = false)
public class ApiDocsConfig {

    @Bean
    ErrorCodeRegistry errorCodeRegistry() {
        return ErrorCodeRegistry.of(FinanceErrorCode.values(), VendorAccessErrorCode.values());
    }
}
