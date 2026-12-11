package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.shared.kernel.time.FiscalReference;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Order numbers: the Nepal fiscal year and a random code, 2083-84-K7Q2M9 (see {@link FiscalReference}). A store's
 * part adds a letter (2083-84-K7Q2M9-A). Orders placed before this format keep theirs (2083/84-000001, HB-1001).
 */
@Component
public class OrderNumbers {

    private final JdbcClient jdbc;
    private final Clock clock;

    public OrderNumbers(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public String next() {
        return FiscalReference.next(clock, candidate -> jdbc.sql("select exists (select 1 from customer_orders where order_number = :n)")
                .param("n", candidate).query(Boolean.class).single());
    }
}
