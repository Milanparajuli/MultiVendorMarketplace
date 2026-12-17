package com.multivendor.marketplace.shared.kernel.tenant;

/** Countable limits of a plan. A missing limit means unlimited. */
public enum Quota {

    MAX_VENDORS(Period.NONE, "Stores in the marketplace (approved or applying).",
            "This marketplace has reached the number of stores its plan allows."),
    MAX_PRODUCTS(Period.NONE, "Products created, all stores together; deleting a draft gives its place back.",
            "This marketplace has reached the number of products its plan allows."),
    ORDERS_PER_DAY(Period.DAY, "Orders placed per day (Nepal time).",
            "This shop cannot take more orders today. Please try again tomorrow."),
    ORDERS_PER_MONTH(Period.MONTH, "Orders placed per calendar month (UTC).",
            "This shop cannot take more orders this month.");

    /** How often the count starts again. */
    public enum Period { NONE, DAY, MONTH }

    private final Period period;
    private final String description;
    private final String exceeded;

    Quota(Period period, String description, String exceeded) {
        this.period = period;
        this.description = description;
        this.exceeded = exceeded;
    }

    public Period period() {
        return period;
    }

    public boolean monthly() {
        return period == Period.MONTH;
    }

    public String description() {
        return description;
    }

    /** What to tell whoever hits the limit. */
    public String exceeded() {
        return exceeded;
    }
}
