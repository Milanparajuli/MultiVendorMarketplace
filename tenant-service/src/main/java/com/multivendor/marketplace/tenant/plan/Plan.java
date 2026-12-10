package com.multivendor.marketplace.tenant.plan;

import com.multivendor.marketplace.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/** A subscription plan. Its features and limits live in plan_features and plan_limits (see PlanService). */
@Entity
@Table(name = "plans")
public class Plan extends BaseEntity {

    @Column(nullable = false, updatable = false)
    private String code;
    @Column(nullable = false)
    private String name;
    private String description;
    @Column(name = "monthly_price", nullable = false)
    private BigDecimal monthlyPrice;
    @Column(nullable = false)
    private boolean active;

    protected Plan() {
    }

    public Plan(String code, String name, String description, BigDecimal monthlyPrice, boolean active) {
        this.code = code;
        update(name, description, monthlyPrice, active);
    }

    public void update(String name, String description, BigDecimal monthlyPrice, boolean active) {
        this.name = name;
        this.description = description;
        this.monthlyPrice = monthlyPrice;
        this.active = active;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getMonthlyPrice() {
        return monthlyPrice;
    }

    public boolean isActive() {
        return active;
    }
}
