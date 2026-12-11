package com.multivendor.marketplace.order.delivery;

import com.multivendor.marketplace.order.OrderErrorCode;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** How this marketplace charges delivery: one flat charge per order, or by distance in bands. Set by its admin. */
@Component
public class DeliverySettings {

    public static final int MAX_BANDS = 20;

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DeliverySettings(JdbcClient jdbc, AuditTrail audit, PlatformTransactionManager transactionManager, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public enum Mode { FLAT, DISTANCE }

    /** @param bands ascending by distance */
    public record Settings(Mode mode, BigDecimal roadFactor, BigDecimal freeOver, List<Band> bands, String updatedBy, Instant updatedAt) {

        /** The charge for a road distance, or null when it is beyond the last band (not delivered). */
        public BigDecimal chargeFor(BigDecimal km) {
            return bands.stream().filter(b -> km.compareTo(b.upToKm()) <= 0).map(Band::charge).findFirst().orElse(null);
        }

        public BigDecimal maxKm() {
            return bands.isEmpty() ? BigDecimal.ZERO : bands.getLast().upToKm();
        }
    }

    public record Band(BigDecimal upToKm, BigDecimal charge) {
    }

    public Settings current() {
        var row = jdbc.sql("select mode, road_factor, free_over, updated_by, updated_at from delivery_settings where id = 1")
                .query((rs, n) -> new Settings(Mode.valueOf(rs.getString("mode")), rs.getBigDecimal("road_factor"),
                        rs.getBigDecimal("free_over"), List.of(), rs.getString("updated_by"), rs.getTimestamp("updated_at").toInstant()))
                .single();
        List<Band> bands = jdbc.sql("select up_to_km, charge from delivery_bands order by up_to_km").query(Band.class).list();
        return new Settings(row.mode(), row.roadFactor(), row.freeOver(), bands, row.updatedBy(), row.updatedAt());
    }

    /** Replaces the settings and bands; distance pricing needs at least one band. Audited. */
    public Settings save(Mode mode, BigDecimal roadFactor, BigDecimal freeOver, List<Band> bands, String actor) {
        List<Band> sorted = bands.stream().map(b -> new Band(b.upToKm().setScale(1, RoundingMode.HALF_UP), b.charge().setScale(2, RoundingMode.HALF_UP)))
                .sorted(java.util.Comparator.comparing(Band::upToKm)).toList();
        if (mode == Mode.DISTANCE && sorted.isEmpty()) {
            throw new BusinessException(OrderErrorCode.DELIVERY_SETTINGS_INVALID, "Add at least one distance band.");
        }
        if (sorted.size() > MAX_BANDS) {
            throw new BusinessException(OrderErrorCode.DELIVERY_SETTINGS_INVALID, "At most " + MAX_BANDS + " bands.");
        }
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).upToKm().compareTo(sorted.get(i - 1).upToKm()) == 0) {
                throw new BusinessException(OrderErrorCode.DELIVERY_SETTINGS_INVALID, "Two bands end at the same distance.");
            }
            if (sorted.get(i).charge().compareTo(sorted.get(i - 1).charge()) < 0) {
                throw new BusinessException(OrderErrorCode.DELIVERY_SETTINGS_INVALID, "A farther band cannot cost less than a nearer one.");
            }
        }
        tx.executeWithoutResult(s -> {
            jdbc.sql("""
                            update delivery_settings set mode = :mode, road_factor = :factor, free_over = :free, updated_by = :actor,
                                   updated_at = :now, version = version + 1 where id = 1""")
                    .param("mode", mode.name()).param("factor", roadFactor.setScale(2, RoundingMode.HALF_UP)).param("free", freeOver)
                    .param("actor", actor).param("now", Timestamp.from(clock.instant())).update();
            jdbc.sql("delete from delivery_bands").update();
            for (Band b : sorted) {
                jdbc.sql("insert into delivery_bands (up_to_km, charge) values (:km, :charge)").param("km", b.upToKm()).param("charge", b.charge()).update();
            }
            audit.record("DELIVERY_SETTINGS_CHANGED", "DELIVERY_SETTINGS", "delivery", Map.of("mode", mode.name(), "bands", sorted.size(),
                    "roadFactor", roadFactor, "freeOver", freeOver == null ? "never" : freeOver));
        });
        return current();
    }
}
