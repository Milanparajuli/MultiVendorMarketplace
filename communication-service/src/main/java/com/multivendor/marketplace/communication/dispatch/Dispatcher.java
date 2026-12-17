package com.multivendor.marketplace.communication.dispatch;

import com.multivendor.marketplace.communication.mail.MailOutbox;
import com.multivendor.marketplace.communication.config.CommunicationProperties;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Works through due items every few seconds, each in its marketplace and on its own virtual thread (sending is mostly
 * waiting for SMTP and FCM). A failure is retried with growing delays; after the last one the item is marked FAILED.
 */
@Component
public class Dispatcher {

    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);

    private final WorkQueue queue;
    private final Expander expander;
    private final Sender sender;
    private final MailOutbox outbox;
    private final CommunicationProperties properties;
    static final java.time.Duration FULL_SWEEP = java.time.Duration.ofSeconds(30);
    private volatile java.time.Instant nextFullSweep = java.time.Instant.MIN;
    private final com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry marketplaces;

    Dispatcher(WorkQueue queue, Expander expander, Sender sender, MailOutbox outbox, CommunicationProperties properties,
               com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry marketplaces) {
        this.marketplaces = marketplaces;
        this.queue = queue;
        this.expander = expander;
        this.sender = sender;
        this.outbox = outbox;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${mvm.communication.dispatch.every}", initialDelayString = "${mvm.communication.dispatch.initial-delay}")
    public void tick() {
        // Marketplaces that just queued work, at once; every marketplace every 30 s, for retries that came due.
        java.time.Instant now = java.time.Instant.now();
        boolean full = !now.isBefore(nextFullSweep);
        if (full) {
            nextFullSweep = now.plus(FULL_SWEEP);
        }
        List<String> keys = full ? marketplaces.marketplaces() : queue.drainPending();
        for (String key : keys) {
            try {
                int handled;
                do {
                    handled = full ? com.multivendor.marketplace.shared.persistence.tenant.TenantRoutingDataSource.visiting(
                            () -> TenantContext.call(key, this::runHere)) : TenantContext.call(key, this::runHere);
                } while (handled == properties.dispatch().batch());
            } catch (RuntimeException ex) {
                log.warn("Could not dispatch the work of marketplace {}; trying again later", key, ex);
            }
        }
    }

    /** Claims and works one batch in every marketplace; returns how many items it claimed. Public for tests. */
    public int runOnce() {
        int claimed = 0;
        for (String key : marketplaces.marketplaces()) {
            claimed += TenantContext.call(key, this::runHere);
        }
        return claimed;
    }

    /** One batch of the current marketplace (its queue is in its own database). */
    private int runHere() {
        List<WorkQueue.Item> items = queue.claim(properties.dispatch().batch());
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> running = items.stream().<Future<?>>map(item -> workers.submit(() -> work(item))).toList();
            for (Future<?> f : running) {
                try {
                    f.get();
                } catch (Exception e) {
                    log.error("Dispatch worker crashed", e);
                }
            }
        }
        return items.size();
    }

    private void work(WorkQueue.Item item) {
        TenantContext.run(item.tenant(), () -> {
            try {
                switch (item.task()) {
                    case EXPAND -> expander.expand(item.refId());
                    case SEND -> sender.send(item.refId());
                    case MAIL -> outbox.send(item.refId());
                }
                queue.done(item);
            } catch (RuntimeException e) {
                String error = e.getClass().getSimpleName() + ": " + e.getMessage();
                log.warn("{} {} failed (attempt {}): {}", item.task(), item.refId(), item.attempts() + 1, error);
                if (!queue.retry(item, error)) {
                    switch (item.task()) {
                        case EXPAND -> expander.giveUp(item.refId());
                        case SEND -> sender.giveUp(item.refId(), error);
                        case MAIL -> outbox.discard(item.refId());
                    }
                    queue.done(item);
                }
            }
        });
    }
}
