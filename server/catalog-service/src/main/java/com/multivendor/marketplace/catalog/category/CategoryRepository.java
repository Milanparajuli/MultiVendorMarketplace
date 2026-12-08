package com.multivendor.marketplace.catalog.category;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    boolean existsBySlug(String slug);

    @Query("""
            select count(c) > 0 from Category c
            where ((:parentId is null and c.parentId is null) or c.parentId = :parentId)
              and lower(c.name) = lower(:name) and c.id <> :excludeId
            """)
    boolean siblingNameTaken(UUID parentId, String name, UUID excludeId);

    List<Category> findAllByOrderByPathAsc();

    List<Category> findByActiveTrueOrderByPathAsc();
}
