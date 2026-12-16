package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.web.ErrorResponses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Database failures in the standard envelope. Constraint names, SQL and values are logged, never returned.
 * Services should check business rules first and throw a specific code; these are the safety net.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class DataExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DataExceptionHandler.class);

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handleOptimisticLock(OptimisticLockingFailureException ex) {
        log.info("Concurrent modification rejected: {}", ex.getMessage());
        return ErrorResponses.of(CommonErrorCode.CONCURRENT_MODIFICATION);
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiResponse<Void>> handlePessimisticLock(PessimisticLockingFailureException ex) {
        log.warn("Lock conflict: {}", ex.getMessage());
        return ErrorResponses.of(CommonErrorCode.CONCURRENT_MODIFICATION);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleIntegrity(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return ErrorResponses.of(CommonErrorCode.CONFLICT);
    }

    /** A statement ran past its timeout: the request took too long, report it as a server timeout. */
    @ExceptionHandler(QueryTimeoutException.class)
    public ResponseEntity<ApiResponse<Void>> handleQueryTimeout(QueryTimeoutException ex) {
        log.error("Database statement timed out: {}", ex.getMessage());
        return ErrorResponses.of(CommonErrorCode.GATEWAY_TIMEOUT);
    }

    /** No connection could be obtained in time (pool exhausted or database down). */
    @ExceptionHandler({TransientDataAccessResourceException.class, CannotCreateTransactionException.class,
            org.springframework.jdbc.CannotGetJdbcConnectionException.class})
    public ResponseEntity<ApiResponse<Void>> handleTransient(Exception ex) {
        // A connection refused for a reason of its own (a marketplace being upgraded) keeps its code.
        for (Throwable t = ex.getCause(); t != null && t != t.getCause(); t = t.getCause()) {
            if (t instanceof com.multivendor.marketplace.shared.kernel.error.BusinessException business) {
                log.warn("Database refused: {}", business.getMessage());
                return ErrorResponses.of(business.getErrorCode());
            }
        }
        log.error("Database unavailable", ex);
        return ErrorResponses.of(CommonErrorCode.SERVICE_UNAVAILABLE);
    }
}
