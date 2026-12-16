package com.multivendor.marketplace.shared.persistence.tenant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Rolls a new version of the service's marketplace schema out to every marketplace it holds, in the background, so
 * start-up does not wait for hundreds of databases. Shortly after start-up and then every {@code every}, it takes the
 * marketplaces that are behind in batches of {@code batch}, migrating {@code parallel} at a time. A marketplace another
 * instance is migrating is skipped (it holds the lock); a failed one is recorded and retried with backoff. A marketplace
 * used before its turn is migrated on that use ({@link MarketplaceRegistry#ensureCurrent}).
 */
public class MarketplaceMigrations implements ApplicationListener<ApplicationReadyEvent>, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(MarketplaceMigrations.class);

    private final MarketplaceRegistry schemas;
    private final Duration every;
    private final Duration delay;
    private final int batch;
    private final int parallel;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("marketplace-migrations").factory());

    public MarketplaceMigrations(MarketplaceRegistry schemas, Duration every, Duration delay, int batch, int parallel) {
        this.schemas = schemas;
        this.every = every;
        this.delay = delay;
        this.batch = Math.max(1, batch);
        this.parallel = Math.max(1, parallel);
    }

    @Override
    public void onApplicationEvent(ApplicationReadyEvent event) {
        if (every.isZero() || every.isNegative()) {
            return;
        }
        timer.scheduleWithFixedDelay(this::runQuietly, delay.toMillis(), every.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void runQuietly() {
        try {
            int done = run();
            if (done > 0) {
                log.info("Migrated {} marketplace schema(s) to this version", done);
            }
        } catch (RuntimeException ex) {
            log.warn("Marketplace migrations stopped early; trying again later", ex);
        }
    }

    /** @return how many marketplaces were migrated by this instance now */
    public int run() {
        Set<String> tried = new HashSet<>();
        int done = 0;
        try (ExecutorService workers = Executors.newFixedThreadPool(parallel, Thread.ofVirtual().name("marketplace-migration-", 0).factory())) {
            while (true) {
                List<String> next = schemas.behind(batch + tried.size()).stream().filter(tried::add).limit(batch).toList();
                if (next.isEmpty()) {
                    return done;
                }
                List<Callable<Boolean>> tasks = next.stream().<Callable<Boolean>>map(key -> () -> schemas.migrateIfFree(key)).toList();
                for (Future<Boolean> f : workers.invokeAll(tasks)) {
                    if (f.get()) {
                        done++;
                    }
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return done;
        } catch (ExecutionException ex) {
            throw new IllegalStateException(ex.getCause());
        }
    }

    @Override
    public void destroy() {
        timer.shutdownNow();
    }
}
