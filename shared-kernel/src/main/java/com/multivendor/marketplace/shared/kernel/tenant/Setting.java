package com.multivendor.marketplace.shared.kernel.tenant;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;

/**
 * A business rule each marketplace may have its own value for, set by the super-admin (on the plan, or for one
 * marketplace). Values are text in a canonical form, checked against the type and bounds here, so a service
 * can never receive a value it cannot use. A marketplace without a value uses the default.
 *
 * <p>A change applies from then on: what was already decided (an order's payment deadline, a payment's
 * expiry) keeps the value it was decided with.
 */
public enum Setting {

    TIME_ZONE(Type.ZONE, "Asia/Kathmandu", null, null,
            "The marketplace's time zone: when its daily and weekly jobs run, and how dates are shown."),
    ORDER_PAYMENT_WINDOW(Type.DURATION, "PT24H", "PT15M", "P6D",
            "How long a customer has to pay a prepaid order before it is cancelled and its stock released. With "
                    + "ORDER_RESERVATION_GRACE it stays within inventory's longest hold (7 days)."),
    ORDER_ACCEPTANCE_WINDOW(Type.DURATION, "PT24H", "PT1H", "P7D",
            "How long a store has to accept its part of an order before it is cancelled."),
    ORDER_RESERVATION_GRACE(Type.DURATION, "PT1H", "PT0S", "PT24H",
            "Extra time stock stays held after the payment deadline, for payments still being confirmed."),
    ORDER_VERIFICATION_WINDOW(Type.DURATION, "PT48H", "PT1H", "P3D",
            "Once a customer reports a bank transfer or QR payment, how long the order and its stock wait for staff to "
                    + "verify it (counted from the report; the deadline is only ever extended, once per order)."),
    ORDER_DELIVERY_CHARGE(Type.MONEY, "500", "0", "100000",
            "Delivery charge per order, in rupees."),
    PAYMENT_REVIEW_AFTER(Type.DURATION, "PT72H", "PT1H", "P30D",
            "How long an online payment may stay unconfirmed before finance is asked to review it."),
    COMMISSION_MIN_BPS(Type.INTEGER, "0", "0", "5000",
            "Lowest commission the marketplace may charge, in basis points (100 = 1%). Category rates and commission "
                    + "rules are set within COMMISSION_MIN_BPS and COMMISSION_MAX_BPS, and checkout keeps every rate inside them."),
    COMMISSION_MAX_BPS(Type.INTEGER, "5000", "0", "5000",
            "Highest commission the marketplace may charge, in basis points (5000 = 50%).");

    public enum Type { DURATION, MONEY, INTEGER, ZONE }

    private final Type type;
    private final String defaultValue;
    private final String min;
    private final String max;
    private final String description;

    Setting(Type type, String defaultValue, String min, String max, String description) {
        this.type = type;
        this.defaultValue = defaultValue;
        this.min = min;
        this.max = max;
        this.description = description;
    }

    public Type type() {
        return type;
    }

    public String defaultValue() {
        return defaultValue;
    }

    public String min() {
        return min;
    }

    public String max() {
        return max;
    }

    public String description() {
        return description;
    }

    /**
     * The value in canonical form (e.g. "PT2H" for "pt120m", "250.00" for "250").
     *
     * @throws IllegalArgumentException with a message fit for the person who typed it
     */
    public String normalize(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > 64) {
            throw new IllegalArgumentException("must not be empty");
        }
        String value = raw.strip();
        return switch (type) {
            case DURATION -> {
                Duration d;
                try {
                    d = Duration.parse(value.toUpperCase(java.util.Locale.ROOT));
                } catch (DateTimeException ex) {
                    throw new IllegalArgumentException("must be an ISO-8601 duration such as PT30M, PT24H or P2D");
                }
                if (d.compareTo(Duration.parse(min)) < 0 || d.compareTo(Duration.parse(max)) > 0) {
                    throw new IllegalArgumentException("must be between " + min + " and " + max);
                }
                yield d.toString();
            }
            case MONEY -> {
                if (!value.matches("^-?\\d{1,12}(\\.\\d+)?$")) {
                    throw new IllegalArgumentException("must be an amount such as 500 or 499.50");
                }
                BigDecimal m = new BigDecimal(value);
                if (m.scale() > 2 || m.compareTo(new BigDecimal(min)) < 0 || m.compareTo(new BigDecimal(max)) > 0) {
                    throw new IllegalArgumentException("must be between " + min + " and " + max + " with at most 2 decimals");
                }
                yield m.setScale(2).toPlainString();
            }
            case INTEGER -> {
                long n;
                try {
                    n = Long.parseLong(value);
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException("must be a whole number");
                }
                if (n < Long.parseLong(min) || n > Long.parseLong(max)) {
                    throw new IllegalArgumentException("must be between " + min + " and " + max);
                }
                yield Long.toString(n);
            }
            case ZONE -> {
                try {
                    yield ZoneId.of(value).getId();
                } catch (DateTimeException ex) {
                    throw new IllegalArgumentException("must be a time zone such as Asia/Kathmandu");
                }
            }
        };
    }
}
