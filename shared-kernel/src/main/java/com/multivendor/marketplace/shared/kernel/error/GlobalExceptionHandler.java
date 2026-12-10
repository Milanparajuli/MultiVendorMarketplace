package com.multivendor.marketplace.shared.kernel.error;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.web.ErrorResponses;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns every exception that reaches a controller into the standard envelope. Messages are
 * written for end users: internal details (stack traces, SQL, class names, rejected values) never leave the service.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException ex) {
        ErrorCode code = ex.getErrorCode();
        if (code.httpStatus().is5xxServerError()) {
            log.warn("Business failure {}: {}", code.code(), ex.getMessage());
        } else {
            log.debug("Business rejection {}: {}", code.code(), ex.getMessage());
        }
        return ErrorResponses.of(code, ex.getMessage(), ex.getFieldErrors());
    }

    /** Invalid {@code @Valid @RequestBody} or {@code @ModelAttribute} input. */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBind(BindException ex) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getBindingResult().getFieldErrors().forEach(fe -> errors.add(toFieldError(fe)));
        ex.getBindingResult().getGlobalErrors()
                .forEach(ge -> errors.add(new ApiFieldError(null, ge.getCode(), ge.getDefaultMessage())));
        return validationFailed(errors);
    }

    /** Invalid {@code @RequestParam}, {@code @PathVariable} or other method parameters with constraints. */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(HandlerMethodValidationException ex) {
        List<ApiFieldError> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String parameter = result.getMethodParameter().getParameterName();
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                if (error instanceof FieldError fe) {
                    errors.add(toFieldError(fe));
                } else {
                    errors.add(new ApiFieldError(parameter, lastCode(error), error.getDefaultMessage()));
                }
            }
        });
        return validationFailed(errors);
    }

    /** Constraint violations raised by {@code @Validated} beans below the controller layer. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException ex) {
        List<ApiFieldError> errors = ex.getConstraintViolations().stream()
                .map(v -> new ApiFieldError(leafName(v.getPropertyPath()), constraintName(v), v.getMessage()))
                .toList();
        return validationFailed(errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotReadable(HttpMessageNotReadableException ex) {
        for (Throwable cause = ex.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof PayloadTooLargeException) {
                return ErrorResponses.of(CommonErrorCode.PAYLOAD_TOO_LARGE);
            }
            if (cause instanceof JacksonException jackson) {
                String field = jsonPath(jackson);
                if (field != null) {
                    return ErrorResponses.of(CommonErrorCode.VALIDATION_FAILED, CommonErrorCode.VALIDATION_FAILED.defaultMessage(),
                            List.of(new ApiFieldError(field, "INVALID_FORMAT", "has an invalid value")));
                }
            }
        }
        return ErrorResponses.of(CommonErrorCode.MALFORMED_REQUEST);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException ex) {
        return validationFailed(List.of(new ApiFieldError(ex.getParameterName(), "Required", "is required")));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingHeader(MissingRequestHeaderException ex) {
        return validationFailed(List.of(new ApiFieldError(ex.getHeaderName(), "Required", "header is required")));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return validationFailed(List.of(new ApiFieldError(ex.getName(), "INVALID_FORMAT", "has an invalid value")));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        ResponseEntity<ApiResponse<Void>> response = ErrorResponses.of(CommonErrorCode.METHOD_NOT_ALLOWED);
        HttpHeaders headers = new HttpHeaders();
        headers.addAll(response.getHeaders());
        if (ex.getSupportedHttpMethods() != null) {
            headers.setAllow(ex.getSupportedHttpMethods());
        }
        return new ResponseEntity<>(response.getBody(), headers, response.getStatusCode());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleMediaType(HttpMediaTypeNotSupportedException ex) {
        return ErrorResponses.of(CommonErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return ErrorResponses.of(CommonErrorCode.NOT_ACCEPTABLE);
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNoRoute(Exception ex) {
        return ErrorResponses.of(CommonErrorCode.NOT_FOUND);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse<Void>> handleUploadSize(MaxUploadSizeExceededException ex) {
        return ErrorResponses.of(CommonErrorCode.PAYLOAD_TOO_LARGE);
    }

    /** A call to another service failed at the network level. */
    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ApiResponse<Void>> handleResourceAccess(ResourceAccessException ex) {
        CommonErrorCode code = ExceptionClassifier.isTimeout(ex) ? CommonErrorCode.GATEWAY_TIMEOUT : CommonErrorCode.SERVICE_UNAVAILABLE;
        log.warn("Downstream call failed ({}): {}", code.code(), ex.getMessage());
        return ErrorResponses.of(code);
    }

    /** Framework exceptions that already carry an HTTP status, including {@code ResponseStatusException}. */
    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ApiResponse<Void>> handleErrorResponse(ErrorResponseException ex) {
        int status = ex.getStatusCode().value();
        if (status >= 500) {
            log.error("Request failed with status {}", status, ex);
        }
        return ErrorResponses.of(CommonErrorCode.forStatus(status));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return ErrorResponses.of(CommonErrorCode.INTERNAL_ERROR);
    }

    private static ResponseEntity<ApiResponse<Void>> validationFailed(List<ApiFieldError> errors) {
        return ErrorResponses.of(CommonErrorCode.VALIDATION_FAILED, CommonErrorCode.VALIDATION_FAILED.defaultMessage(), errors);
    }

    private static ApiFieldError toFieldError(FieldError fe) {
        return new ApiFieldError(fe.getField(), fe.isBindingFailure() ? "INVALID_FORMAT" : fe.getCode(),
                fe.isBindingFailure() ? "has an invalid value" : fe.getDefaultMessage());
    }

    private static String lastCode(MessageSourceResolvable error) {
        String[] codes = error.getCodes();
        return codes == null || codes.length == 0 ? "Invalid" : codes[codes.length - 1];
    }

    private static String constraintName(ConstraintViolation<?> violation) {
        return violation.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName();
    }

    private static String leafName(Path path) {
        String name = null;
        for (Path.Node node : path) {
            name = node.getName();
        }
        return name;
    }

    /** The JSON path of the offending value, e.g. {@code items[0].quantity}, or {@code null} if unknown. */
    private static String jsonPath(JacksonException ex) {
        StringBuilder path = new StringBuilder();
        for (JacksonException.Reference ref : ex.getPath()) {
            if (ref.getPropertyName() != null) {
                if (!path.isEmpty()) {
                    path.append('.');
                }
                path.append(ref.getPropertyName());
            } else if (ref.getIndex() >= 0) {
                path.append('[').append(ref.getIndex()).append(']');
            }
        }
        return path.isEmpty() ? null : path.toString();
    }
}
