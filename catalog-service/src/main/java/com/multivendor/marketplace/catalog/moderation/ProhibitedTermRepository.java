package com.multivendor.marketplace.catalog.moderation;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProhibitedTermRepository extends JpaRepository<ProhibitedTerm, UUID> {

    boolean existsByTermIgnoreCase(String term);

    List<ProhibitedTerm> findAllByOrderByTermAsc();
}
