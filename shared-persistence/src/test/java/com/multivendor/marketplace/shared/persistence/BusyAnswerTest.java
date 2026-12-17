package com.multivendor.marketplace.shared.persistence;

import com.multivendor.marketplace.shared.persistence.tenant.MarketplaceBusyException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLTransientConnectionException;

import static org.assertj.core.api.Assertions.assertThat;

/** A marketplace with no connection free answers 503 MARKETPLACE_BUSY with Retry-After, however Spring wrapped it. */
class BusyAnswerTest {

    final DataExceptionHandler handler = new DataExceptionHandler();

    static SQLTransientConnectionException busy() {
        return new SQLTransientConnectionException("all in use", null, new MarketplaceBusyException("m", "all in use"));
    }

    @Test
    void jdbcAndJpaPathsBothAnswerBusy() {
        for (Exception ex : new Exception[]{
                new CannotGetJdbcConnectionException("no connection", busy()),
                new CannotCreateTransactionException("no transaction", new RuntimeException(busy()))}) {
            var response = handler.handleTransient(ex);
            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getBody().code()).isEqualTo("MARKETPLACE_BUSY");
            assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("2");
        }
    }

    @Test
    void aDatabaseThatIsDownIsNotReportedAsBusy() {
        var response = handler.handleTransient(new CannotGetJdbcConnectionException("down", new java.sql.SQLException("refused", "08001")));
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody().code()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getHeaders().getFirst("Retry-After")).isNull();
    }
}
