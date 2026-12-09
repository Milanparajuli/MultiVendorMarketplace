package com.multivendor.marketplace.catalog.category;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * A shelf of the catalogue. Its commission rate and return window apply to orders placed while it is set;
 * orders copy them at checkout, so changing them never alters past orders (guide 4.4).
 */
@Entity
@Table(name = "categories")
public class Category extends BaseEntity {

    public static final int MAX_DEPTH = 3;

    @Column(name = "parent_id", updatable = false)
    private UUID parentId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(nullable = false, length = 100, unique = true, updatable = false)
    private String slug;

    @Column(nullable = false, length = 320, unique = true, updatable = false)
    private String path;

    @Column(nullable = false, updatable = false)
    private short depth;

    @Column(name = "commission_rate_bps", nullable = false)
    private int commissionRateBps;

    @Column(name = "return_window_days", nullable = false)
    private int returnWindowDays;

    @Column(nullable = false)
    private boolean active = true;

    protected Category() {
    }

    /**
     * @param slug    globally unique, used in URLs ("handicrafts-meditation")
     * @param segment this level's part of the path ("meditation"), unique among siblings
     */
    public Category(Category parent, String name, String slug, String segment, int commissionRateBps, int returnWindowDays) {
        this.parentId = parent == null ? null : parent.getId();
        this.name = name;
        this.slug = slug;
        this.path = parent == null ? segment : parent.path + "/" + segment;
        this.depth = (short) (parent == null ? 1 : parent.depth + 1);
        this.commissionRateBps = commissionRateBps;
        this.returnWindowDays = returnWindowDays;
    }

    public void update(String name, int commissionRateBps, int returnWindowDays, boolean active) {
        this.name = name;
        this.commissionRateBps = commissionRateBps;
        this.returnWindowDays = returnWindowDays;
        this.active = active;
    }

    public UUID getParentId() {
        return parentId;
    }

    public String getName() {
        return name;
    }

    public String getSlug() {
        return slug;
    }

    public String getPath() {
        return path;
    }

    public int getDepth() {
        return depth;
    }

    public int getCommissionRateBps() {
        return commissionRateBps;
    }

    public int getReturnWindowDays() {
        return returnWindowDays;
    }

    public boolean isActive() {
        return active;
    }
}
