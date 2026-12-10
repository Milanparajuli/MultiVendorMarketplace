package com.multivendor.marketplace.shared.kernel.client;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.SimpleErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Translates an error response from another service. Client errors that are meaningful to the caller
 * (400, 404, 409, 422, 429) are relayed with the downstream code and message, which services write to be
 * user-safe. 401/403 mean our own credentials or contract are wrong: logged and reported as 502.
 * Server errors become 503. Callers may catch {@link BusinessException} and translate by code.
 */
class DownstreamErrorHandler implements RestClient.ResponseSpec.ErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(DownstreamErrorHandler.class);
    private static final int MAX_ERROR_BODY_BYTES = 64 * 1024;

    private final JsonMapper jsonMapper;

    DownstreamErrorHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void handle(HttpRequest request, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        ApiResponse<Object> body = readEnvelope(response);

        if (status == 400 || status == 404 || status == 409 || status == 422 || status == 429) {
            if (body != null && body.code() != null) {
                List<ApiFieldError> errors = body.errors() == null ? List.of() : body.errors();
                throw new BusinessException(new SimpleErrorCode(body.code(), HttpStatus.valueOf(status), body.message()),
                        body.message(), errors);
            }
            throw new BusinessException(CommonErrorCode.forStatus(status));
        }
        if (status == 401 || status == 403) {
            log.error("Internal call {} {} was refused with {}; check service credentials and scopes",
                    request.getMethod(), request.getURI().getPath(), status);
            throw new BusinessException(CommonErrorCode.UPSTREAM_ERROR);
        }
        log.warn("Internal call {} {} failed with {}", request.getMethod(), request.getURI().getPath(), status);
        throw new BusinessException(status >= 500 ? CommonErrorCode.SERVICE_UNAVAILABLE : CommonErrorCode.UPSTREAM_ERROR);
    }

    private ApiResponse<Object> readEnvelope(ClientHttpResponse response) {
        try (InputStream in = response.getBody()) {
            byte[] bytes = in.readNBytes(MAX_ERROR_BODY_BYTES);
            if (bytes.length == 0) {
                return null;
            }
            return jsonMapper.readValue(bytes, new TypeReference<ApiResponse<Object>>() {
            });
        } catch (IOException | JacksonException ex) {
            return null;
        }
    }
}
