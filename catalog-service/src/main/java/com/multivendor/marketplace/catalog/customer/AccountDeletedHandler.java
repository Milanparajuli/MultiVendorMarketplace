package com.multivendor.marketplace.catalog.customer;

import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import com.multivendor.marketplace.shared.persistence.event.EventHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

/** A customer closed their account: wishlist, alerts and views go; reviews and questions stay, anonymised. */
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
