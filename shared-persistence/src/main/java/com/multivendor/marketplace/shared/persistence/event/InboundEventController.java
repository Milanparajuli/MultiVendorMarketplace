package com.multivendor.marketplace.shared.persistence.event;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.event.EventEnvelope;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.Authentication;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;

/** Receives integration events from other services. Needs a service token with scope {@code events.deliver}. */
@RestController
public class InboundEventController {

    private final InboundEventService service;
    private final org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas;

    public InboundEventController(InboundEventService service,
                                  org.springframework.beans.factory.ObjectProvider<com.multivendor.marketplace.shared.persistence.tenant.MarketplaceRegistry> schemas) {
        this.service = service;
        this.schemas = schemas;
    }

    @PostMapping("/internal/v1/events")
    @PreAuthorize("hasAuthority('SCOPE_events.deliver')")
    public ApiResponse<Void> receive(@Valid @RequestBody EventEnvelope event, Authentication caller) {
        // A service may only deliver its own events: its token subject is its client id, which is also its event source.
        if (!event.source().equals(caller.getName())) {
            throw new BusinessException(CommonErrorCode.FORBIDDEN);
        }
        // A new marketplace: its schema (with the inbox that records this event) must exist before the event is recorded.
        if ("tenant.created".equals(event.type()) && "tenant-service".equals(event.source()) && event.tenant() != null) {
            schemas.ifAvailable(s -> s.prepare(event.tenant()));
        }
        // The handler works in the event's marketplace, whatever header the call carried.
        boolean processed = event.tenant() == null ? service.receive(event)
                : com.multivendor.marketplace.shared.kernel.tenant.TenantContext.call(event.tenant(), () -> service.receive(event));
        return processed ? ApiResponse.ok("Event processed.") : ApiResponse.ok("Event already processed.");
    }
}
