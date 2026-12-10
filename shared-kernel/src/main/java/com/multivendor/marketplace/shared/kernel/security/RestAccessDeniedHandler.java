package com.multivendor.marketplace.shared.kernel.security;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/** Answers authenticated-but-not-allowed requests with a 403 in the standard envelope. */
public class RestAccessDeniedHandler implements AccessDeniedHandler {

    private final ApiResponseWriter writer;

    public RestAccessDeniedHandler(ApiResponseWriter writer) {
        this.writer = writer;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException ex) throws IOException {
        writer.writeError(response, CommonErrorCode.FORBIDDEN, CommonErrorCode.FORBIDDEN.defaultMessage());
    }
}
