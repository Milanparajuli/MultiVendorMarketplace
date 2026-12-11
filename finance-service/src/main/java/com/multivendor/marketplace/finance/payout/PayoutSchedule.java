package com.multivendor.marketplace.finance.payout;

import com.multivendor.marketplace.finance.FinanceErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.tenant.Setting;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The days the marketplace pays its stores, set by its admin. On those days stores owed money are due. */
@Service
public class PayoutSchedule {

    /** How far back and ahead a payout day is looked for (a monthly schedule has one at least every 31 days). */
    private static final int SEARCH_DAYS = 62;

    public enum Frequency { WEEKLY, MONTHLY }

    /** weekdays: 1 Monday .. 7 Sunday; monthDays: 1..31 (past the month's end = its last day). */
    public record Schedule(Frequency frequency, List<Integer> weekdays, List<Integer> monthDays, String updatedBy, Instant updatedAt) {

        public boolean isPayoutDay(LocalDate day) {
            return switch (frequency) {
                case WEEKLY -> weekdays.contains(day.getDayOfWeek().getValue());
                case MONTHLY -> monthDays.stream().anyMatch(d -> Math.min(d, day.lengthOfMonth()) == day.getDayOfMonth());
            };
        }

        /** The latest payout day on or before {@code day}. */
        public Optional<LocalDate> lastOnOrBefore(LocalDate day) {
            for (int i = 0; i <= SEARCH_DAYS; i++) {
                if (isPayoutDay(day.minusDays(i))) {
                    return Optional.of(day.minusDays(i));
                }
            }
            return Optional.empty();
        }

        /** The first payout day after {@code day}. */
        public Optional<LocalDate> nextAfter(LocalDate day) {
            for (int i = 1; i <= SEARCH_DAYS; i++) {
                if (isPayoutDay(day.plusDays(i))) {
                    return Optional.of(day.plusDays(i));
                }
            }
            return Optional.empty();
        }
    }

    private final JdbcClient jdbc;
    private final TenantEntitlements entitlements;
    private final AuditTrail audit;
    private final Clock clock;

    public PayoutSchedule(JdbcClient jdbc, TenantEntitlements entitlements, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.entitlements = entitlements;
        this.audit = audit;
        this.clock = clock;
    }

    /** Today in the marketplace's time zone. */
    public LocalDate today() {
        return LocalDate.now(clock.withZone(ZoneId.of(entitlements.setting(Setting.TIME_ZONE))));
    }

    /** Empty until the admin sets one: then nothing is ever due. */
    @Transactional(readOnly = true)
    public Optional<Schedule> current() {
        return jdbc.sql("select frequency, weekdays, month_days, updated_by, updated_at from payout_schedule where id = 1")
                .query((rs, n) -> new Schedule(Frequency.valueOf(rs.getString(1)), ints(rs.getArray(2)), ints(rs.getArray(3)),
                        rs.getString(4), rs.getTimestamp(5).toInstant()))
                .optional();
    }

    @Transactional
    public Schedule set(Frequency frequency, List<Integer> weekdays, List<Integer> monthDays) {
        List<Integer> days = clean(frequency == Frequency.WEEKLY ? weekdays : monthDays, frequency == Frequency.WEEKLY ? 7 : 31);
        Integer[] none = new Integer[0];
        Integer[] chosen = days.toArray(Integer[]::new);
        String actor = CurrentUser.require().id().toString();
        jdbc.sql("""
                        insert into payout_schedule (id, frequency, weekdays, month_days, updated_by, updated_at)
                        values (1, :f, cast(:w as smallint[]), cast(:m as smallint[]), :by, :now)
                        on conflict (id) do update set frequency = excluded.frequency, weekdays = excluded.weekdays,
                            month_days = excluded.month_days, updated_by = excluded.updated_by, updated_at = excluded.updated_at""")
                .param("f", frequency.name())
                .param("w", frequency == Frequency.WEEKLY ? chosen : none).param("m", frequency == Frequency.MONTHLY ? chosen : none)
                .param("by", actor).param("now", Timestamp.from(clock.instant())).update();
        audit.record("PAYOUT_SCHEDULE_SET", "PAYOUT_SCHEDULE", "1", Map.of("frequency", frequency.name(), "days", days));
        return current().orElseThrow();
    }

    private static List<Integer> clean(List<Integer> days, int max) {
        List<Integer> sorted = days == null ? List.of() : days.stream().distinct().sorted().toList();
        if (sorted.isEmpty() || sorted.getFirst() < 1 || sorted.getLast() > max) {
            throw new BusinessException(FinanceErrorCode.PAYOUT_SCHEDULE_INVALID);
        }
        return sorted;
    }

    private static List<Integer> ints(java.sql.Array array) throws java.sql.SQLException {
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values).map(v -> ((Number) v).intValue()).toList();
    }
}
