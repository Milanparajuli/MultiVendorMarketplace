package com.multivendor.marketplace.inventory.reservation;

import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.inventory.event.InventoryEvents;
import com.multivendor.marketplace.inventory.stock.MovementType;
import com.multivendor.marketplace.inventory.stock.StockLedger;
import com.multivendor.marketplace.inventory.stock.StockLevels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Holds stock for orders (guide 5.3-5.4). Called by the order service with its own token; every operation is
 * idempotent on the order's reference, so a retried call never reserves, releases or dispatches twice.
 *
 * <p>Reservation is all-or-nothing: if any line cannot be held, nothing is held and the caller learns which
 * lines failed. The row locks make "who gets the last unit" a strict first-come rule.
 */
@Service
public class ReservationService {

    private static final Logger log = LoggerFactory.getLogger(ReservationService.class);
    private static final int EXPIRY_BATCH = 100;

    private final StockLedger ledger;
    private final InventoryEvents events;
    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public ReservationService(StockLedger ledger, InventoryEvents events, JdbcClient jdbc, AuditTrail audit, Clock clock,
                              PlatformTransactionManager transactionManager) {
        this.ledger = ledger;
        this.events = events;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public Reservation reserve(String reference, Instant expiresAt, List<Line> lines) {
        String actor = CurrentUser.actorOrSystem();
        try {
            return tx.execute(status -> {
                Optional<Reservation> existing = find(reference);
                if (existing.isPresent()) {
                    return sameRequest(existing.get(), lines);
                }
                Map<UUID, StockLevels> stock = ledger.lock(lines.stream().map(Line::variantId).toList());
                List<ApiFieldError> problems = new ArrayList<>();
                for (int i = 0; i < lines.size(); i++) {
                    Line line = lines.get(i);
                    StockLevels levels = stock.get(line.variantId());
                    if (levels == null) {
                        problems.add(new ApiFieldError("lines[" + i + "].variantId", "NotStocked", "is not stocked"));
                    } else if (levels.available() < line.quantity()) {
                        problems.add(new ApiFieldError("lines[" + i + "].quantity", "Available",
                                "only " + Math.max(levels.available(), 0) + " available"));
                    }
                }
                if (!problems.isEmpty()) {
                    throw new BusinessException(InventoryErrorCode.INSUFFICIENT_STOCK,
                            InventoryErrorCode.INSUFFICIENT_STOCK.defaultMessage(), problems);
                }
                UUID id = UuidV7.generate();
                Instant now = clock.instant();
                jdbc.sql("""
                                insert into reservations (id, reference, status, expires_at, created_at, updated_at)
                                values (:id, :reference, 'ACTIVE', :expiresAt, :now, :now)
                                """)
                        .param("id", id).param("reference", reference)
                        .param("expiresAt", expiresAt == null ? null : Timestamp.from(expiresAt)).param("now", Timestamp.from(now))
                        .update();
                for (Line line : sorted(lines)) {
                    ledger.record(stock.get(line.variantId()), 0, line.quantity(), 0, MovementType.RESERVE, null, reference, actor);
                    jdbc.sql("""
                                    insert into reservation_lines (reservation_id, variant_id, quantity, status, updated_at)
                                    values (:id, :variantId, :quantity, 'RESERVED', :now)
                                    """)
                            .param("id", id).param("variantId", line.variantId()).param("quantity", line.quantity())
                            .param("now", Timestamp.from(now))
                            .update();
                }
                audit.record("STOCK_RESERVED", "RESERVATION", id, Map.of("reference", reference, "lines", lines.size()));
                return find(reference).orElseThrow();
            });
        } catch (DuplicateKeyException race) {
            // Another request with the same reference committed first: answer as for a retry.
            return tx.execute(status -> sameRequest(find(reference).orElseThrow(), lines));
        }
    }

    /** The order is paid or cash on delivery: the hold no longer expires. */
    public Reservation confirm(String reference) {
        return tx.execute(status -> {
            Reservation reservation = find(reference).orElseThrow(() -> new BusinessException(InventoryErrorCode.RESERVATION_NOT_FOUND));
            jdbc.sql("update reservations set expires_at = null, updated_at = :now, version = version + 1 where id = :id")
                    .param("now", Timestamp.from(clock.instant())).param("id", reservation.id()).update();
            audit.record("RESERVATION_CONFIRMED", "RESERVATION", reservation.id(), Map.of("reference", reference));
            return find(reference).orElseThrow();
        });
    }

    /**
     * Keeps the stock held until {@code until} (a payment is being verified). Only ever later: an earlier time, or
     * a hold that no longer expires (confirmed), is left as it is. Idempotent.
     *
     * @throws BusinessException RESERVATION_EXPIRED if the hold has already ended
     */
    public Reservation extend(String reference, Instant until) {
        return tx.execute(status -> {
            Reservation reservation = find(reference).orElseThrow(() -> new BusinessException(InventoryErrorCode.RESERVATION_NOT_FOUND));
            if (!"ACTIVE".equals(reservation.status())) {
                throw new BusinessException(InventoryErrorCode.RESERVATION_EXPIRED);
            }
            Instant now = clock.instant();
            if (until.isAfter(now.plus(java.time.Duration.ofDays(30)))) {
                throw BusinessException.invalidField("until", "Max", "must be within 30 days");
            }
            int changed = jdbc.sql("""
                            update reservations set expires_at = :until, updated_at = :now, version = version + 1
                            where id = :id and status = 'ACTIVE' and expires_at is not null and expires_at < :until and expires_at >= :now""")
                    .param("until", Timestamp.from(until)).param("now", Timestamp.from(now)).param("id", reservation.id()).update();
            if (changed == 0 && reservation.expiresAt() != null && reservation.expiresAt().isBefore(now)) {
                // Past its time but not yet swept: as good as expired.
                throw new BusinessException(InventoryErrorCode.RESERVATION_EXPIRED);
            }
            if (changed > 0) {
                audit.record("RESERVATION_EXTENDED", "RESERVATION", reservation.id(), Map.of("reference", reference, "until", until.toString()));
            }
            return find(reference).orElseThrow();
        });
    }

    /** Releases held lines (all of them when {@code variantIds} is empty): the order or part of it was cancelled. */
    public Reservation release(String reference, Set<UUID> variantIds, String reason) {
        return settle(reference, variantIds, MovementType.RELEASE, reason);
    }

    /** Units leave with the shipment: physical and reserved both go down (guide 5.3). */
    public Reservation dispatch(String reference, Set<UUID> variantIds) {
        return settle(reference, variantIds, MovementType.DISPATCH, null);
    }

    // ---- for order-service events: act only on what is still held; anything else is already settled ----------

    /** The order was paid: an active hold stops expiring. A missing or closed reservation is left alone. */
    public void confirmHeld(String reference) {
        tx.executeWithoutResult(status -> {
            int updated = jdbc.sql("""
                            update reservations set expires_at = null, updated_at = :now, version = version + 1
                            where reference = :reference and status = 'ACTIVE' and expires_at is not null
                            """)
                    .param("now", Timestamp.from(clock.instant())).param("reference", reference).update();
            if (updated > 0) {
                audit.recordAs("order-service", "RESERVATION_CONFIRMED", "RESERVATION", reference, Map.of("reference", reference));
            }
        });
    }

    /** Releases the listed lines (all when empty) that are still held; expired, released or shipped lines are skipped. */
    public void releaseHeld(String reference, Set<UUID> variantIds, String reason) {
        settleHeld(reference, variantIds, MovementType.RELEASE, reason);
    }

    /**
     * Ships the listed lines that are still held. A line that is no longer held cannot be shipped from the hold; that
     * means the hold expired before payment was confirmed, which order-service's deadlines are set to prevent, so it is
     * logged as an error for a stock correction instead of being retried forever.
     */
    public void dispatchHeld(String reference, Set<UUID> variantIds) {
        Reservation settled = settleHeld(reference, variantIds, MovementType.DISPATCH, null);
        if (settled != null) {
            settled.lines().stream()
                    .filter(l -> variantIds.contains(l.variantId()) && !"DISPATCHED".equals(l.status()))
                    .forEach(l -> log.error("Order {} shipped variant {} whose hold was {}; correct its stock with an ADJUSTMENT",
                            reference, l.variantId(), l.status()));
        }
    }

    private Reservation settleHeld(String reference, Set<UUID> variantIds, MovementType type, String reason) {
        return tx.execute(status -> {
            Optional<Reservation> locked = jdbc.sql("select id, reference from reservations where reference = :reference for update")
                    .param("reference", reference)
                    .query((rs, n) -> new Reservation(rs.getObject("id", UUID.class), rs.getString("reference"), null, null, null, List.of()))
                    .optional();
            if (locked.isEmpty()) {
                return null;
            }
            closeLines(locked.get(), variantIds, type, reason, "order-service");
            return find(reference).orElseThrow();
        });
    }

    public Optional<Reservation> find(String reference) {
        return jdbc.sql("select id, reference, status, expires_at, created_at from reservations where reference = :reference")
                .param("reference", reference)
                .query((rs, n) -> new Reservation(rs.getObject("id", UUID.class), rs.getString("reference"), rs.getString("status"),
                        Optional.ofNullable(rs.getTimestamp("expires_at")).map(Timestamp::toInstant).orElse(null),
                        rs.getTimestamp("created_at").toInstant(), List.of()))
                .optional()
                .map(r -> new Reservation(r.id(), r.reference(), r.status(), r.expiresAt(), r.createdAt(), lines(r.id())));
    }

    static final int EXPIRY_BATCH_SIZE = EXPIRY_BATCH;

    /** Releases up to one batch of unpaid holds whose time is up (guide 5.4); several instances may run this. */
    public int expireBatch() {
        Integer count = tx.execute(status -> {
            List<Reservation> due = jdbc.sql("""
                            select id, reference from reservations
                            where status = 'ACTIVE' and expires_at is not null and expires_at < :now
                            order by expires_at limit :limit for update skip locked
                            """)
                    .param("now", Timestamp.from(clock.instant())).param("limit", EXPIRY_BATCH)
                    .query((rs, n) -> new Reservation(rs.getObject("id", UUID.class), rs.getString("reference"), "ACTIVE",
                            null, null, List.of()))
                    .list();
            for (Reservation reservation : due) {
                closeLines(reservation, Set.of(), MovementType.EXPIRE, "Unpaid order expired", "system");
                events.reservationExpired(reservation.id(), reservation.reference());
                audit.recordAs("system", "RESERVATION_EXPIRED", "RESERVATION", reservation.id(), Map.of("reference", reservation.reference()));
            }
            return due.size();
        });
        if (count != null && count > 0) {
            log.info("Released {} expired reservations", count);
        }
        return count == null ? 0 : count;
    }

    private Reservation settle(String reference, Set<UUID> variantIds, MovementType type, String reason) {
        String actor = CurrentUser.actorOrSystem();
        return tx.execute(status -> {
            Reservation reservation = jdbc.sql("select id, reference from reservations where reference = :reference for update")
                    .param("reference", reference)
                    .query((rs, n) -> new Reservation(rs.getObject("id", UUID.class), rs.getString("reference"), null, null, null, List.of()))
                    .optional()
                    .orElseThrow(() -> new BusinessException(InventoryErrorCode.RESERVATION_NOT_FOUND));
            List<ReservationLine> current = lines(reservation.id());
            String target = type == MovementType.DISPATCH ? "DISPATCHED" : "RELEASED";
            for (UUID variantId : variantIds) {
                ReservationLine line = current.stream().filter(l -> l.variantId().equals(variantId)).findFirst()
                        .orElseThrow(() -> new BusinessException(InventoryErrorCode.RESERVATION_LINE_NOT_RESERVED));
                // Repeating the same call is fine; anything else on a settled line is a conflict.
                if (!"RESERVED".equals(line.status()) && !target.equals(line.status())) {
                    throw new BusinessException(InventoryErrorCode.RESERVATION_LINE_NOT_RESERVED);
                }
            }
            closeLines(reservation, variantIds, type, reason, actor);
            audit.record("RESERVATION_" + target, "RESERVATION", reservation.id(),
                    Map.of("reference", reference, "variants", variantIds.isEmpty() ? "all" : variantIds.toString()));
            return find(reference).orElseThrow();
        });
    }

    /** Settles the still-reserved lines (all, or those listed) and closes the reservation when none remain. */
    private void closeLines(Reservation reservation, Set<UUID> variantIds, MovementType type, String reason, String actor) {
        List<ReservationLine> open = lines(reservation.id()).stream()
                .filter(l -> "RESERVED".equals(l.status()))
                .filter(l -> variantIds.isEmpty() || variantIds.contains(l.variantId()))
                .toList();
        Map<UUID, StockLevels> stock = ledger.lock(open.stream().map(ReservationLine::variantId).toList());
        String lineStatus = switch (type) {
            case DISPATCH -> "DISPATCHED";
            case EXPIRE -> "EXPIRED";
            default -> "RELEASED";
        };
        Instant now = clock.instant();
        for (ReservationLine line : open.stream().sorted(Comparator.comparing(ReservationLine::variantId)).toList()) {
            int q = line.quantity();
            int physicalDelta = type == MovementType.DISPATCH ? -q : 0;
            ledger.record(stock.get(line.variantId()), physicalDelta, -q, 0, type, reason, reservation.reference(), actor);
            jdbc.sql("update reservation_lines set status = :status, updated_at = :now where reservation_id = :id and variant_id = :variantId")
                    .param("status", lineStatus).param("now", Timestamp.from(now)).param("id", reservation.id())
                    .param("variantId", line.variantId())
                    .update();
        }
        jdbc.sql("""
                        update reservations set status = 'CLOSED', updated_at = :now, version = version + 1
                        where id = :id and not exists (
                            select 1 from reservation_lines where reservation_id = :id and status = 'RESERVED')
                        """)
                .param("now", Timestamp.from(now)).param("id", reservation.id())
                .update();
    }

    private Reservation sameRequest(Reservation existing, List<Line> lines) {
        Map<UUID, Integer> requested = new java.util.HashMap<>();
        lines.forEach(l -> requested.put(l.variantId(), l.quantity()));
        Map<UUID, Integer> held = new java.util.HashMap<>();
        existing.lines().forEach(l -> held.put(l.variantId(), l.quantity()));
        if (!requested.equals(held)) {
            throw new BusinessException(InventoryErrorCode.RESERVATION_REFERENCE_CONFLICT);
        }
        return existing;
    }

    private List<ReservationLine> lines(UUID reservationId) {
        return jdbc.sql("select variant_id, quantity, status from reservation_lines where reservation_id = :id order by variant_id")
                .param("id", reservationId)
                .query((rs, n) -> new ReservationLine(rs.getObject("variant_id", UUID.class), rs.getInt("quantity"), rs.getString("status")))
                .list();
    }

    private static List<Line> sorted(Collection<Line> lines) {
        return lines.stream().sorted(Comparator.comparing(Line::variantId)).toList();
    }

    public record Line(UUID variantId, int quantity) {
    }

    public record ReservationLine(UUID variantId, int quantity, String status) {
    }

    public record Reservation(UUID id, String reference, String status, Instant expiresAt, Instant createdAt,
                              List<ReservationLine> lines) {
    }
}
