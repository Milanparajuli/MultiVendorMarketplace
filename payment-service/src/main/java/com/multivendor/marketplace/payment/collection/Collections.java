package com.multivendor.marketplace.payment.collection;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantEntitlements;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Money received per day, by how it came: cash on delivery against online (eSewa, Khalti, QR, bank transfer).
 * Counted on the day it was paid, in the marketplace's time zone, once verified (cash is counted when a second
 * person confirms what the courier handed over). Cash recorded and not yet verified is shown apart.
 */
@Service
public class Collections {

    public static final int MAX_DAYS = 92;

    private final JdbcClient jdbc;
    private final TenantEntitlements entitlements;
    private final Clock clock;

    public Collections(JdbcClient jdbc, TenantEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    /**
     * @param online             eSewa + Khalti + QR + bank transfer
     * @param cashWaiting        cash recorded by staff, not yet verified (not in total)
     */
    public record Day(LocalDate date, BigDecimal cashOnDelivery, BigDecimal esewa, BigDecimal khalti, BigDecimal qr, BigDecimal bankTransfer,
                      BigDecimal online, BigDecimal total, int payments, BigDecimal cashWaiting) {
    }

    public record Report(String timeZone, LocalDate today, Day todayTotals, Day rangeTotals, List<Day> days) {
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(zone()));
    }

    /** Newest day first; from and to are included. */
    @Transactional(readOnly = true)
    public Report between(LocalDate from, LocalDate to) {
        if (to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw BusinessException.invalidField("from", "Range", "must be on or before to, at most " + MAX_DAYS + " days apart");
        }
        ZoneId zone = zone();
        Timestamp start = Timestamp.from(from.atStartOfDay(zone).toInstant());
        Timestamp end = Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant());
        Map<LocalDate, Acc> days = new TreeMap<>(java.util.Comparator.reverseOrder());
        for (LocalDate d = to; !d.isBefore(from); d = d.minusDays(1)) {
            days.put(d, new Acc());
        }
        jdbc.sql("""
                        select (paid_at at time zone :zone)::date as day, channel, sum(amount) as amount, count(*) as n from (
                            select paid_at, provider as channel, paid_amount as amount from payment_attempts
                            where status = 'PAID' and paid_at >= :start and paid_at < :end
                            union all
                            select paid_at, method, verified_amount from manual_payments
                            where status = 'VERIFIED' and paid_at >= :start and paid_at < :end
                            union all
                            select paid_at, 'COD_WAITING', claimed_amount from manual_payments
                            where status = 'SUBMITTED' and method = 'CASH_ON_DELIVERY' and paid_at >= :start and paid_at < :end
                        ) m group by 1, 2""")
                .param("zone", zone.getId()).param("start", start).param("end", end)
                .query((rs, n) -> {
                    Acc a = days.get(rs.getObject("day", LocalDate.class));
                    if (a != null) {
                        a.add(rs.getString("channel"), rs.getBigDecimal("amount"), rs.getInt("n"));
                    }
                    return null;
                }).list();
        List<Day> list = new ArrayList<>();
        Acc all = new Acc();
        days.forEach((d, a) -> {
            list.add(a.day(d));
            all.merge(a);
        });
        LocalDate today = today();
        Day todayTotals = list.stream().filter(d -> d.date().equals(today)).findFirst().orElse(new Acc().day(today));
        return new Report(zone.getId(), today, todayTotals, all.day(null), list);
    }

    private ZoneId zone() {
        return ZoneId.of(entitlements.setting(com.multivendor.marketplace.shared.kernel.tenant.Setting.TIME_ZONE));
    }

    private static final class Acc {
        private final Map<String, BigDecimal> amounts = new TreeMap<>();
        private int payments;

        void add(String channel, BigDecimal amount, int n) {
            amounts.merge(channel, amount, BigDecimal::add);
            if (!"COD_WAITING".equals(channel)) {
                payments += n;
            }
        }

        void merge(Acc other) {
            other.amounts.forEach((k, v) -> amounts.merge(k, v, BigDecimal::add));
            payments += other.payments;
        }

        private BigDecimal get(String channel) {
            return amounts.getOrDefault(channel, BigDecimal.ZERO).setScale(2);
        }

        Day day(LocalDate date) {
            BigDecimal online = get("ESEWA").add(get("KHALTI")).add(get("QR")).add(get("BANK_TRANSFER"));
            BigDecimal cod = get("CASH_ON_DELIVERY");
            return new Day(date, cod, get("ESEWA"), get("KHALTI"), get("QR"), get("BANK_TRANSFER"), online, cod.add(online), payments,
                    get("COD_WAITING"));
        }
    }
}
