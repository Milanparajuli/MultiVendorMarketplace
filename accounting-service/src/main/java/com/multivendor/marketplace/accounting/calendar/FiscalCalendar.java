package com.multivendor.marketplace.accounting.calendar;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

/**
 * Fiscal years and their 12 monthly periods, created the first time anything is dated in them (a marketplace that
 * starts mid-year gets that year only). Creation is race-free: unique keys plus "on conflict do nothing".
 */
@Component
public class FiscalCalendar {

    private final JdbcClient jdbc;
    private final Clock clock;

    public FiscalCalendar(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Period(UUID id, UUID fiscalYearId, int number, int bsYear, int bsMonth, LocalDate startsOn, LocalDate endsOn,
                         String status, String fiscalLabel) {

        public boolean closed() {
            return "CLOSED".equals(status);
        }
    }

    public Period periodFor(LocalDate date) {
        return find(date).orElseGet(() -> {
            ensureYear(BsCalendar.toBs(date).fiscalYear());
            return find(date).orElseThrow();
        });
    }

    /**
     * Where something that happened on {@code date} is booked: its own period, or when that is closed the first open
     * period after it (the entry is then dated that period's first day; guide 14.7).
     */
    public Period openPeriodFor(LocalDate date) {
        Period period = periodFor(date);
        while (period.closed()) {
            period = periodFor(period.endsOn().plusDays(1));
        }
        return period;
    }

    public Period today() {
        return periodFor(BsCalendar.nepalDate(clock.instant()));
    }

    public Optional<Period> byId(UUID id) {
        return jdbc.sql(SELECT + " where p.id = :id").param("id", id).query(Period.class).optional();
    }

    public void ensureYear(int fiscalYear) {
        int[][] months = BsCalendar.fiscalMonths(fiscalYear);
        LocalDate start = BsCalendar.toAd(new BsCalendar.BsDate(months[0][0], months[0][1], 1));
        LocalDate end = BsCalendar.toAd(new BsCalendar.BsDate(months[11][0], months[11][1], BsCalendar.monthLength(months[11][0], months[11][1])));
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                        insert into fiscal_years (id, bs_year, label, starts_on, ends_on, status, created_at, updated_at)
                        values (:id, :year, :label, :start, :end, 'OPEN', :now, :now) on conflict (bs_year) do nothing""")
                .param("id", UuidV7.generate()).param("year", fiscalYear).param("label", BsCalendar.fiscalLabel(fiscalYear))
                .param("start", start).param("end", end).param("now", now).update();
        UUID yearId = jdbc.sql("select id from fiscal_years where bs_year = :year").param("year", fiscalYear).query(UUID.class).single();
        for (int i = 0; i < 12; i++) {
            int y = months[i][0];
            int m = months[i][1];
            jdbc.sql("""
                            insert into periods (id, fiscal_year_id, number, bs_year, bs_month, starts_on, ends_on, status, created_at, updated_at)
                            values (:id, :year, :number, :bsYear, :bsMonth, :start, :end, 'OPEN', :now, :now)
                            on conflict (fiscal_year_id, number) do nothing""")
                    .param("id", UuidV7.generate()).param("year", yearId).param("number", i + 1).param("bsYear", y).param("bsMonth", m)
                    .param("start", BsCalendar.toAd(new BsCalendar.BsDate(y, m, 1)))
                    .param("end", BsCalendar.toAd(new BsCalendar.BsDate(y, m, BsCalendar.monthLength(y, m))))
                    .param("now", now).update();
        }
    }

    /** @throws BusinessException PERIOD_CLOSED for a closed period: manual vouchers never move to another period */
    public Period requireOpen(LocalDate date) {
        Period period = periodFor(date);
        if (period.closed()) {
            throw new BusinessException(AccountingErrorCode.PERIOD_CLOSED);
        }
        return period;
    }

    private Optional<Period> find(LocalDate date) {
        return jdbc.sql(SELECT + " where :d between p.starts_on and p.ends_on").param("d", date).query(Period.class).optional();
    }

    private static final String SELECT = """
            select p.id, p.fiscal_year_id, p.number, p.bs_year, p.bs_month, p.starts_on, p.ends_on, p.status, f.label as fiscal_label
            from periods p join fiscal_years f on f.id = p.fiscal_year_id""";
}
