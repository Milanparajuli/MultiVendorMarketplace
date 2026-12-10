package com.multivendor.marketplace.vendor.domain;

import com.multivendor.marketplace.shared.persistence.UuidV7;
import jakarta.persistence.Column;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import org.springframework.data.domain.Persistable;

import java.util.UUID;

/** Rows that are inserted once and never changed (the database rejects updates and deletes). */
@MappedSuperclass
public abstract class AppendOnlyRecord implements Persistable<UUID> {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id = UuidV7.generate();

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return true;
    }
}
