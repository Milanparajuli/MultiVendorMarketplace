package com.multivendor.marketplace.catalog.moderation;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
// Deleting sets deleted_at; every JPA read skips deleted rows.
@org.hibernate.annotations.SoftDelete(strategy = org.hibernate.annotations.SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
@Table(name = "prohibited_terms")
public class ProhibitedTerm extends BaseEntity {

    @Column(nullable = false, length = 60, updatable = false)
    private String term;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    protected ProhibitedTerm() {
    }

    public ProhibitedTerm(String term, UUID createdBy) {
        this.term = term;
        this.createdBy = createdBy;
    }

    public String getTerm() {
        return term;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}
