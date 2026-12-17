package com.multivendor.marketplace.communication.notify;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** The marketplace's choice of what its staff are told, and whether stores are told about low stock. */
@Component
public class AlertSettings {

    /** One kind of staff notification. {@code email} only counts while {@code enabled}. */
    public record StaffAlert(NotificationKind kind, boolean enabled, boolean email) {
    }

    public record Settings(boolean notifyStores, List<StaffAlert> staff) {
    }

    private final JdbcClient jdbc;

    public AlertSettings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public boolean notifyStoresOfLowStock() {
        return jdbc.sql("select notify_stores from low_stock_alerts").query(Boolean.class).optional().orElse(true);
    }

    @Transactional(readOnly = true)
    public StaffAlert staff(NotificationKind kind) {
        return jdbc.sql("select enabled, email from staff_alerts where kind = :kind").param("kind", kind.name())
                .query((rs, n) -> new StaffAlert(kind, rs.getBoolean("enabled"), rs.getBoolean("email"))).optional()
                .orElse(new StaffAlert(kind, kind.onByDefault(), true));
    }

    @Transactional(readOnly = true)
    public Settings get() {
        return new Settings(notifyStoresOfLowStock(),
                Arrays.stream(NotificationKind.values()).filter(NotificationKind::staff).map(this::staff).toList());
    }

    @Transactional
    public void save(Settings settings) {
        jdbc.sql("""
                        insert into low_stock_alerts (notify_stores) values (:stores)
                        on conflict (id) do update set notify_stores = :stores""")
                .param("stores", settings.notifyStores()).update();
        for (StaffAlert a : settings.staff()) {
            if (a.kind() == null || !a.kind().staff()) {
                throw BusinessException.invalidField("staff", "Kind", "is not a staff notification");
            }
            jdbc.sql("""
                            insert into staff_alerts (kind, enabled, email) values (:kind, :enabled, :email)
                            on conflict (kind) do update set enabled = :enabled, email = :email""")
                    .param("kind", a.kind().name()).param("enabled", a.enabled()).param("email", a.email()).update();
        }
    }
}
