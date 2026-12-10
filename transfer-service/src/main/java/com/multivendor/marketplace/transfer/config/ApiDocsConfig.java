package com.multivendor.marketplace.transfer.config;

import com.multivendor.marketplace.transfer.TransferErrorCode;
import com.multivendor.marketplace.shared.kernel.docs.ErrorCodeRegistry;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccessErrorCode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The error codes this service can return, listed per HTTP status in its API documentation.
 */
@Configuration(proxyBeanMethods = false)
public class ApiDocsConfig {

    @Bean
    ErrorCodeRegistry errorCodeRegistry() {
        return ErrorCodeRegistry.of(TransferErrorCode.values(), VendorAccessErrorCode.values());
    }
}
