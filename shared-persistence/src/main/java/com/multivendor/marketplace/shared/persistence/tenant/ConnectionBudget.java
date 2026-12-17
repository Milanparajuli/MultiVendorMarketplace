package com.multivendor.marketplace.shared.persistence.tenant;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * How many connections to marketplace databases one service instance may have open at once, across all
 * marketplaces. Each open connection holds a permit until it is really closed.
 *
 * <p>When none is free, the idle connections of the least recently used other marketplace are closed (a connection
 * cannot move to another database, so one is closed and the other opened), and the caller waits up to
 * {@code wait} for a permit. If none comes, the caller gets a {@link MarketplaceBusyException}: a fast 503, never a
 * long hang. Without this, connections grow with the number of busy marketplaces until PostgreSQL refuses them all.
 */
final class ConnectionBudget {

    private final int max;
    private final Semaphore permits;
    private final Duration wait;
    private final Consumer<String> reclaimIdleExcept;

    /**
     * @param max               open marketplace connections this instance may hold
     * @param wait              how long to wait for one to come free
     * @param reclaimIdleExcept closes idle connections of another marketplace than the one given
     */
    ConnectionBudget(int max, Duration wait, Consumer<String> reclaimIdleExcept) {
        if (max < 1) {
            throw new IllegalArgumentException("The connection budget needs at least one connection");
        }
        this.max = max;
        this.permits = new Semaphore(max, true);
        this.wait = wait;
        this.reclaimIdleExcept = reclaimIdleExcept;
    }

    int max() {
        return max;
    }

    int open() {
        return max - permits.availablePermits();
    }

    /** Takes a permit for a new connection to the marketplace's database, reclaiming an idle one if needed. */
    void take(String tenantKey) throws SQLException {
        if (permits.tryAcquire()) {
            return;
        }
        reclaimIdleExcept.accept(tenantKey);
        try {
            if (permits.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) {
                return;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        SQLTransientConnectionException busy = new SQLTransientConnectionException(
                "All " + max + " marketplace database connections of this instance are in use");
        busy.initCause(new MarketplaceBusyException(tenantKey, busy.getMessage()));
        throw busy;
    }

    void give() {
        permits.release();
    }

    /** The connection, giving its permit back once when it is closed (by the pool) or aborted. */
    Connection track(Connection connection) {
        AtomicBoolean returned = new AtomicBoolean();
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("unwrap") && ((Class<?>) args[0]).isInstance(proxy)) {
                        return proxy;
                    }
                    if (name.equals("isWrapperFor") && ((Class<?>) args[0]).isInstance(proxy)) {
                        return true;
                    }
                    try {
                        return method.invoke(connection, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    } finally {
                        if ((name.equals("close") || name.equals("abort")) && returned.compareAndSet(false, true)) {
                            give();
                        }
                    }
                });
    }
}
