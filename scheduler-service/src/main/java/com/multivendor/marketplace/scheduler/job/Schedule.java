package com.multivendor.marketplace.scheduler.job;

import org.springframework.scheduling.support.CronExpression;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * When a job runs for a marketplace: every fixed interval, or on a cron (Spring's 6 fields: second minute hour
 * day-of-month month day-of-week) in the marketplace's time zone, so "0 30 3 * * *" is 03:30 in Kathmandu for a
 * Nepali marketplace. Exactly one of the two.
 */
public record Schedule(Duration every, String cron) {

    public Schedule {
        if ((every == null) == (cron == null || cron.isBlank())) {
            throw new IllegalArgumentException("needs exactly one of every or cron");
        }
        cron = cron == null ? null : cron.strip();
    }

    public static Schedule of(Duration every, String cron) {
        return new Schedule(every, cron == null || cron.isBlank() ? null : cron);
    }

    /** The first run strictly after {@code after}. */
    public Instant next(Instant after, ZoneId zone) {
        if (every != null) {
            return after.plus(every);
        }
        ZonedDateTime next = CronExpression.parse(cron).next(after.atZone(zone));
        if (next == null) {
            throw new IllegalStateException("cron " + cron + " never runs again");
        }
        return next.toInstant();
    }

    /** Why this schedule is not allowed (too frequent, invalid, never runs), or null when it is fine. */
    public String problem(Duration minEvery) {
        if (every != null) {
            if (every.isNegative() || every.isZero()) {
                return "must be a positive interval";
            }
            if (every.compareTo(minEvery) < 0) {
                return "must not be more frequent than every " + minEvery;
            }
            if (every.compareTo(Duration.ofDays(31)) > 0) {
                return "must run at least once a month";
            }
            return null;
        }
        CronExpression expression;
        try {
            expression = CronExpression.parse(cron);
        } catch (IllegalArgumentException ex) {
            return "is not a valid cron expression (6 fields: second minute hour day month weekday)";
        }
        // The tightest gap over a week of runs, in UTC (any zone has the same gaps but for one DST hour).
        ZonedDateTime t = ZonedDateTime.parse("2027-01-04T00:00:00Z");
        ZonedDateTime end = t.plusDays(32);
        ZonedDateTime previous = expression.next(t);
        if (previous == null || previous.isAfter(end)) {
            return "must run at least once a month";
        }
        for (int i = 0; i < 2000; i++) {
            ZonedDateTime next = expression.next(previous);
            if (next == null || next.isAfter(end)) {
                break;
            }
            if (Duration.between(previous, next).compareTo(minEvery) < 0) {
                return "must not be more frequent than every " + minEvery;
            }
            previous = next;
        }
        return null;
    }

    /** For people: "every PT1M" or "cron 0 30 3 * * *". */
    public String describe() {
        return every != null ? "every " + every : "cron " + cron;
    }
}
