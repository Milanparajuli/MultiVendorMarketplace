package com.multivendor.marketplace.shared.kernel.error;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.web.ErrorResponses;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Replaces Spring Boot's default {@code /error} page so that errors raised outside controllers
 * (servlet filters, the gateway proxy, the container) use the same envelope.
 */
@RestController
public class ApiErrorController implements ErrorController {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorController.class);

    @RequestMapping("${server.error.path:/error}")
    public ResponseEntity<ApiResponse<Void>> error(HttpServletRequest request) {
        Throwable ex = (Throwable) request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
        Object statusAttr = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int status = statusAttr instanceof Integer s ? s : 500;

        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof BusinessException be) {
                return ErrorResponses.of(be.getErrorCode(), be.getMessage(), be.getFieldErrors());
            }
            if (t instanceof PayloadTooLargeException) {
                return ErrorResponses.of(CommonErrorCode.PAYLOAD_TOO_LARGE);
            }
        }
        if (ex != null && ExceptionClassifier.isTimeout(ex)) {
            log.warn("Upstream timeout: {}", ex.getMessage());
            return ErrorResponses.of(CommonErrorCode.GATEWAY_TIMEOUT);
        }
        if (ex != null && ExceptionClassifier.isConnectionFailure(ex)) {
            log.warn("Upstream unavailable: {}", ex.getMessage());
            return ErrorResponses.of(CommonErrorCode.SERVICE_UNAVAILABLE);
        }
        if (status >= 500) {
            log.error("Request failed with status {}", status, ex);
        }
        return ErrorResponses.of(CommonErrorCode.forStatus(status));
    }
}
