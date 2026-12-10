package com.multivendor.marketplace.accounting.ledger;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Gap-free numbers per kind and fiscal year (journal vouchers, invoices, credit notes), as IRD requires for tax
 * invoices. The row stays locked until the caller's transaction ends, so a rolled-back document gives its number
 * back and two documents never share one. Call inside a transaction.
 */
@Component
public class DocumentNumbers {

    private final JdbcClient jdbc;

    public DocumentNumbers(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public long next(String kind, String fiscalYear) {
        return jdbc.sql("""
                        insert into document_sequences (kind, fiscal_year, next_value) values (:kind, :fy, 2)
                        on conflict (kind, fiscal_year) do update set next_value = document_sequences.next_value + 1
                        returning next_value - 1""")
                .param("kind", kind).param("fy", fiscalYear).query(Long.class).single();
    }
}
