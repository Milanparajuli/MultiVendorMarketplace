package com.multivendor.marketplace.order.orders;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Order numbers by Nepal's fiscal year: 2083/84-000001, 2083/84-000002, ... and from 1 again on Shrawan 1
 * (2084/85-000001). A store's part adds a letter (2083/84-000001-A). Taken in its own statement before the order's
 * transaction, so checkouts do not wait on each other; an abandoned checkout leaves a gap, as with any order number.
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
        String fiscalYear = NepalFiscalYear.label(LocalDate.ofInstant(clock.instant(), NepalFiscalYear.NEPAL));
        long n = jdbc.sql("""
                        insert into order_number_sequences (fiscal_year, next_value) values (:fy, 2)
                        on conflict (fiscal_year) do update set next_value = order_number_sequences.next_value + 1
                        returning next_value - 1""")
                .param("fy", fiscalYear).query(Long.class).single();
        return fiscalYear + "-" + "%06d".formatted(n);
    }
}
