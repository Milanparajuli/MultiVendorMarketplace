package com.multivendor.marketplace.shared.persistence.event;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;

/**
 * Receives one type of integration event. Runs in the same transaction that records the event as received,
 * so a failure rolls both back and the sender retries. Events can arrive late or out of order: compare
 * {@link EventEnvelope#occurredAt()} with what you have stored before applying.
 */
public interface EventHandler {

    String eventType();

    /** The only service allowed to send this event type (its client id); events of this type from any other are refused. */
    String source();

    void handle(EventEnvelope event);
}
