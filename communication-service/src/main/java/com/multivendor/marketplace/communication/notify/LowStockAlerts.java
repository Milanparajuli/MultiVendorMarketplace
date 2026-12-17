package com.multivendor.marketplace.communication.notify;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Who the marketplace wants told when a variant reaches its low-stock level. */
@Component
public class LowStockAlerts {

    public record Choice(boolean notifyStores, boolean emailAdmins) {
    }

    private final JdbcClient jdbc;

    public LowStockAlerts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Choice get() {
        return jdbc.sql("select notify_stores, email_admins from low_stock_alerts").query(Choice.class).optional()
                .orElse(new Choice(true, false));
    }

    @Transactional
    public void save(Choice choice) {
        jdbc.sql("""
                        insert into low_stock_alerts (notify_stores, email_admins) values (:stores, :admins)
                        on conflict (id) do update set notify_stores = :stores, email_admins = :admins""")
                .param("stores", choice.notifyStores()).param("admins", choice.emailAdmins()).update();
    }
}
