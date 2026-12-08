package com.multivendor.marketplace.common.security;

import com.multivendor.marketplace.common.error.CommonErrorCode;
import com.multivendor.marketplace.common.web.ApiResponseWriter;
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
