package com.multivendor.marketplace.shared.persistence.tenant;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient;
import com.multivendor.marketplace.shared.kernel.tenant.TenantDirectoryClient.MarketplaceEntry;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sets up marketplaces this service never heard about: those created before the service existed (it was added
 * to the platform later), or whose {@code tenant.created} event it missed. Asks tenant-service for every
 * marketplace shortly after start-up and then regularly, and prepares the schema of each open one it does not
 * hold. Marketplaces still being set up are left to their event, except that a service which finished its part
 * reports ready again (the first report may have been lost); closed ones are left alone.
 *
 * <p>Initializers run with a payload holding only the ids (no first administrator: that came with the original
 * event, to the services that existed then).
 */
public class TenantCatchUp implements ApplicationListener<ApplicationReadyEvent>, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(TenantCatchUp.class);
    private static final Set<TenantStatus> OPEN = EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);

    private final MarketplaceRegistry schemas;
    private final TenantDirectoryClient directory;
    private final List<TenantInitializer> initializers;
    private final String serviceName;
    private final Duration every;
    private final Duration delay;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().name("tenant-catch-up").factory());

    public TenantCatchUp(MarketplaceRegistry schemas, TenantDirectoryClient directory, List<TenantInitializer> initializers, String serviceName,
                         Duration every, Duration delay) {
        this.schemas = schemas;
        this.directory = directory;
        this.initializers = initializers;
        this.serviceName = serviceName;
        this.every = every;
        this.delay = delay;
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
            run();
        } catch (RuntimeException ex) {
            log.debug("Could not check for marketplaces to set up; trying again later", ex);
        }
    }

    /** @return how many marketplaces were set up now */
    public int run() {
        List<MarketplaceEntry> all = InternalResponses.data(directory.list());
        int done = 0;
        for (MarketplaceEntry m : all) {
            if (m.status() == TenantStatus.PROVISIONING) {
                reportReadyAgain(m);
                continue;
            }
            if (!OPEN.contains(m.status()) || schemas.holds(m.tenantId().toString())) {
                continue;
            }
            try {
                schemas.prepare(m.tenantId().toString());
                ObjectNode payload = JsonMapper.shared().createObjectNode().put("tenantId", m.tenantId().toString()).put("slug", m.slug())
                        .put("catchUp", true);
                TenantContext.run(m.tenantId().toString(), () -> initializers.forEach(i -> i.initialize(m.tenantId(), payload)));
                log.info("{}: set up marketplace {} ({}), which was created before this service had it", serviceName, m.slug(), m.tenantId());
                done++;
            } catch (RuntimeException ex) {
                log.warn("{}: could not set up marketplace {}; trying again later", serviceName, m.slug(), ex);
            }
        }
        return done;
    }

    /** Repeat-safe on both sides: tenant-service records readiness once. */
    private void reportReadyAgain(MarketplaceEntry m) {
        try {
            if (schemas.setUpDone(m.tenantId().toString())) {
                directory.ready(m.tenantId(), serviceName);
                log.info("{}: reported marketplace {} ready again", serviceName, m.slug());
            }
        } catch (RuntimeException ex) {
            log.warn("{}: could not report marketplace {} ready; trying again later", serviceName, m.slug(), ex);
        }
    }

    @Override
    public void destroy() {
        timer.shutdownNow();
    }
}
