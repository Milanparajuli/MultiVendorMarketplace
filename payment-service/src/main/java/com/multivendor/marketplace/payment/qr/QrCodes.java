package com.multivendor.marketplace.payment.qr;

import com.multivendor.marketplace.payment.PaymentErrorCode;
import com.multivendor.marketplace.payment.upload.FileStore;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The marketplace's QR codes for customers who pay by scanning (Fonepay, bank or wallet QR). Several, each named,
 * because one may fail to scan in some apps. Set by an ADMIN; every change is audited. Removing one hides it
 * (soft delete); payments already reported keep its name. Pictures are files in the uploads folder
 * ({@code qr-codes/<tenant>/<code>-<time>.<ext>}); the database keeps only that path.
 */
@Service
public class QrCodes {

    public static final int MAX_CODES = 10;
    public static final int MAX_BYTES = 1024 * 1024;

    private final JdbcClient jdbc;
    private final FileStore files;
    private final AuditTrail audit;
    private final Clock clock;

    public QrCodes(JdbcClient jdbc, FileStore files, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.files = files;
        this.audit = audit;
        this.clock = clock;
    }

    /** uploaded: the image is served by {@code /api/v1/payments/qr-codes/{id}/image}; otherwise imageUrl links to it. */
    public record QrCode(UUID id, String name, boolean uploaded, String imageUrl, boolean active, int position, Instant updatedAt) {
    }

    public record Image(byte[] bytes, String contentType, Instant updatedAt) {
    }

    private static final String COLUMNS = "id, name, image_path is not null as uploaded, image_url, active, position, updated_at";

    /** Every code not removed, in the order customers see them (for the admin). */
    @Transactional(readOnly = true)
    public List<QrCode> all() {
        return jdbc.sql("select " + COLUMNS + " from payment_qr_codes where deleted_at is null order by position, created_at")
                .query(QrCode.class).list();
    }

    /** The codes customers can pay to now. */
    @Transactional(readOnly = true)
    public List<QrCode> active() {
        return all().stream().filter(QrCode::active).toList();
    }

    @Transactional(readOnly = true)
    public Optional<QrCode> activeCode(UUID id) {
        return active().stream().filter(c -> c.id().equals(id)).findFirst();
    }

    @Transactional
    public QrCode add(String name, byte[] image) {
        String type = contentType(image);
        long count = jdbc.sql("select count(*) from payment_qr_codes where deleted_at is null").query(Long.class).single();
        if (count >= MAX_CODES) {
            throw new BusinessException(PaymentErrorCode.QR_CODE_LIMIT_REACHED);
        }
        UUID id = UuidV7.generate();
        Timestamp now = Timestamp.from(clock.instant());
        String path = store(id, image, type);
        try {
            named(() -> jdbc.sql("""
                            insert into payment_qr_codes (id, name, image_path, active, position, created_by, created_at, updated_at)
                            values (:id, :name, :path, true, :pos, :by, :now, :now)""")
                    .param("id", id).param("name", name).param("path", path).param("pos", (int) count)
                    .param("by", CurrentUser.require().id()).param("now", now).update());
        } catch (RuntimeException e) {
            files.delete(path);
            throw e;
        }
        audit.record("QR_CODE_ADDED", "QR_CODE", id, Map.of("name", name, "bytes", image.length));
        return one(id);
    }

    /** Rename, switch on or off, or move; null leaves a field as it is. */
    @Transactional
    public QrCode change(UUID id, String name, Boolean active, Integer position) {
        QrCode before = one(id);
        named(() -> jdbc.sql("""
                        update payment_qr_codes set name = coalesce(:name, name), active = coalesce(:active, active),
                               position = coalesce(:pos, position), updated_at = :now
                        where id = :id and deleted_at is null""")
                .param("name", name).param("active", active).param("pos", position)
                .param("now", Timestamp.from(clock.instant())).param("id", id).update());
        QrCode after = one(id);
        audit.record("QR_CODE_CHANGED", "QR_CODE", id, Map.of("from", before.name() + (before.active() ? "" : " (off)"),
                "to", after.name() + (after.active() ? "" : " (off)"), "position", after.position()));
        return after;
    }

    /** A new picture for the same code (a link set up before uploads becomes an upload). */
    @Transactional
    public QrCode replaceImage(UUID id, byte[] image) {
        String type = contentType(image);
        String old = jdbc.sql("select image_path from payment_qr_codes where id = :id and deleted_at is null").param("id", id)
                .query((rs, n) -> java.util.Optional.ofNullable(rs.getString(1))).optional()
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.QR_CODE_NOT_FOUND)).orElse(null);
        String path = store(id, image, type);
        jdbc.sql("update payment_qr_codes set image_path = :path, image_url = null, updated_at = :now where id = :id")
                .param("path", path).param("now", Timestamp.from(clock.instant())).param("id", id).update();
        if (old != null && !old.equals(path)) {
            files.delete(old);
        }
        audit.record("QR_CODE_IMAGE_REPLACED", "QR_CODE", id, Map.of("bytes", image.length));
        return one(id);
    }

    /** Soft delete: customers no longer see it; reports that used it keep its name. */
    @Transactional
    public void remove(UUID id) {
        QrCode code = one(id);
        jdbc.sql("update payment_qr_codes set deleted_at = :now, active = false, updated_at = :now where id = :id")
                .param("now", Timestamp.from(clock.instant())).param("id", id).update();
        audit.record("QR_CODE_REMOVED", "QR_CODE", id, Map.of("name", code.name()));
    }

    /** The uploaded picture of a code customers may see (active, not removed). */
    @Transactional(readOnly = true)
    public Optional<Image> image(UUID id) {
        return jdbc.sql("select image_path, updated_at from payment_qr_codes where id = :id and image_path is not null and deleted_at is null and active")
                .param("id", id).query((rs, n) -> Map.entry(rs.getString(1), rs.getTimestamp(2).toInstant())).optional()
                .flatMap(e -> files.read(e.getKey()).map(bytes -> new Image(bytes, typeOf(e.getKey()), e.getValue())));
    }

    /** A new file for each picture (the name changes, so a replaced picture is never served from a cache). */
    private String store(UUID id, byte[] image, String type) {
        String extension = switch (type) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpg";
            default -> "webp";
        };
        return files.save("qr-codes/" + com.multivendor.marketplace.shared.kernel.tenant.TenantContext.requireTenantId(),
                id + "-" + clock.millis() + "." + extension, image);
    }

    private static String typeOf(String path) {
        return path.endsWith(".png") ? "image/png" : path.endsWith(".jpg") ? "image/jpeg" : "image/webp";
    }

    private QrCode one(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from payment_qr_codes where id = :id and deleted_at is null").param("id", id)
                .query(QrCode.class).optional().orElseThrow(() -> new BusinessException(PaymentErrorCode.QR_CODE_NOT_FOUND));
    }

    private static void named(Runnable write) {
        try {
            write.run();
        } catch (DuplicateKeyException e) {
            throw new BusinessException(PaymentErrorCode.QR_CODE_NAME_TAKEN);
        }
    }

    /** By the file's first bytes, not its name or the browser's claim. */
    static String contentType(byte[] b) {
        if (b == null || b.length < 12 || b.length > MAX_BYTES) {
            throw new BusinessException(PaymentErrorCode.QR_IMAGE_INVALID);
        }
        if (starts(b, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (starts(b, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (starts(b, 'R', 'I', 'F', 'F') && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        throw new BusinessException(PaymentErrorCode.QR_IMAGE_INVALID);
    }

    private static boolean starts(byte[] b, int... prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if ((b[i] & 0xFF) != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
