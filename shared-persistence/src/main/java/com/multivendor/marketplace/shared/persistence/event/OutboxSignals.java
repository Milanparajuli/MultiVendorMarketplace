package com.multivendor.marketplace.shared.persistence.event;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The marketplaces that recorded events since the relay last looked, so it relays them at once instead of polling
 * every marketplace's database every second. Marked after commit: the relay never looks before the event exists.
 */
public class OutboxSignals {

    private final Set<String> pending = ConcurrentHashMap.newKeySet();

    public void published(String tenantKey) {
        pending.add(tenantKey);
    }

    List<String> drain() {
        List<String> keys = List.copyOf(pending);
        keys.forEach(pending::remove);
        return keys;
    }
}
