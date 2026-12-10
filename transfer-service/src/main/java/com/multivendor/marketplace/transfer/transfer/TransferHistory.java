package com.multivendor.marketplace.transfer.transfer;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;

/** Appends to a transfer's status history (append-only), in the transaction that changed the status. */
@Component
public class TransferHistory {

    private final JdbcClient jdbc;
    private final Clock clock;

    public TransferHistory(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** from: the status before (null when created); the transfer already holds the new one. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(Transfer transfer, TransferStatus from, UUID actor, String note) {
        jdbc.sql("""
                        insert into transfer_status_history (id, transfer_id, from_status, to_status, actor, note, created_at)
                        values (:id, :transfer, :from, :to, :actor, :note, :at)
                        """)
                .param("id", UuidV7.generate()).param("transfer", transfer.getId())
                .param("from", from == null ? null : from.name()).param("to", transfer.getStatus().name())
                .param("actor", actor.toString()).param("note", note).param("at", Timestamp.from(clock.instant()))
                .update();
    }
}
