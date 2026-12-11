package com.multivendor.marketplace.order.customer;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/** A customer closed their account: their addresses and cart are forgotten. Orders stay, as the law requires. */
@Component
public class AccountDeletedHandler implements EventHandler {

    private final CustomerData data;
    private final JsonMapper json;

    public AccountDeletedHandler(CustomerData data, JsonMapper json) {
        this.data = data;
        this.json = json;
    }

    @Override
    public String eventType() {
        return "auth.account-deleted";
    }

    @Override
    public String source() {
        return "auth-service";
    }

    @Override
    public void handle(EventEnvelope event) {
        data.forget(json.treeToValue(event.payload(), Deleted.class).userId());
    }

    record Deleted(UUID userId) {
    }
}
