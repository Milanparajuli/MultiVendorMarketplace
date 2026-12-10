package com.multivendor.marketplace.accounting.tax;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

/** Records TDS withheld, once per source, for the monthly e-TDS return. Call inside a transaction. */
@Component
public class TdsRegister {

    private final JdbcClient jdbc;
    private final Clock clock;

    public TdsRegister(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void withheld(String sourceId, String payeeType, UUID payeeId, String payeeName, String payeePan, String rule, int rateBps,
                         BigDecimal gross, BigDecimal tds, LocalDate on) {
        if (tds.signum() == 0) {
            return;
        }
        jdbc.sql("""
                        insert into tds_entries (id, source_id, payee_type, payee_id, payee_name, payee_pan, rule, rate_bps, gross, tds, deducted_on,
                                                 status, created_at)
                        values (:id, :source, :type, :payee, :name, :pan, :rule, :rate, :gross, :tds, :on, 'WITHHELD', :now)
                        on conflict (source_id) do nothing""")
                .param("id", UuidV7.generate()).param("source", sourceId).param("type", payeeType).param("payee", payeeId)
                .param("name", payeeName).param("pan", payeePan).param("rule", rule).param("rate", rateBps).param("gross", gross)
                .param("tds", tds).param("on", on).param("now", Timestamp.from(clock.instant())).update();
    }

    /** The payment it was withheld from failed: nothing is owed to IRD for it (unless already deposited). */
    public void cancelled(String sourceId) {
        jdbc.sql("update tds_entries set status = 'CANCELLED' where source_id = :s and deposit_id is null").param("s", sourceId).update();
    }
}
