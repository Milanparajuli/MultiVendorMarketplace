package com.multivendor.marketplace.shared.kernel;

import com.multivendor.marketplace.shared.kernel.api.ApiMessages;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCodeRules;
import com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode;
import com.multivendor.marketplace.shared.kernel.web.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApiMessagesTest {

    @AfterEach
    void reset() {
        MDC.clear();
        ApiMessages.configureSupportEmail(ApiMessages.DEFAULT_SUPPORT_EMAIL);
    }

    @Test
    void commonCodesFollowTheConventions() {
        ErrorCodeRules.verify(CommonErrorCode.values());
    }

    @Test
    void unexpectedFailuresNeverLeakTheirMessage() {
        MDC.put(TraceContext.MDC_KEY, "trace-1234abcd");
        ApiMessages.configureSupportEmail("support@himalbazaar.com");
        String message = ApiMessages.forError(CommonErrorCode.INTERNAL_ERROR, "NullPointerException at Foo.java:42");
        assertThat(message).isEqualTo(
                "Unable to proceed. Please try again or contact IT support at support@himalbazaar.com with reference trace-1234abcd.");
        assertThat(ApiMessages.forError(CommonErrorCode.UPSTREAM_ERROR, "connection reset by db-7.internal"))
                .startsWith("Unable to proceed.");
    }

    @Test
    void timeoutsAndClientErrorsKeepTheirOwnWording() {
        assertThat(ApiMessages.forError(CommonErrorCode.GATEWAY_TIMEOUT, CommonErrorCode.GATEWAY_TIMEOUT.defaultMessage()))
                .isEqualTo("The server took too long to respond. Please try again in a few minutes.");
        assertThat(ApiMessages.forError(CommonErrorCode.VALIDATION_FAILED, null))
                .isEqualTo("Please correct the highlighted fields and try again.");
    }

    @Test
    void badlyWrittenCodesAreReported() {
        ErrorCode lowercase = new SimpleErrorCode("bad_code", HttpStatus.BAD_REQUEST, "no capital and no period");
        ErrorCode leaky = new SimpleErrorCode("LEAKY", HttpStatus.CONFLICT, "Duplicate key, SQL state 23505.");
        ErrorCode serverSide = new SimpleErrorCode("DOMAIN_FAILURE", HttpStatus.INTERNAL_SERVER_ERROR, "Something broke.");
        assertThat(ErrorCodeRules.violations(lowercase, leaky, serverSide)).hasSize(4);
    }

    @Test
    void supportEmailMustBeValid() {
        assertThatThrownBy(() -> ApiMessages.configureSupportEmail("not an email")).isInstanceOf(IllegalStateException.class);
    }
}
