package com.multivendor.marketplace.catalog.web.dto;

import com.multivendor.marketplace.catalog.commission.CommissionRule;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

/** Commission rates are in basis points: 100 = 1%, 1250 = 12.5%. */
public final class CommissionDtos {

    private CommissionDtos() {
    }

    /**
     * Leave out {@code vendorId} for every store and {@code categoryId} for every category (both out: the whole
     * marketplace). {@code startsAt} empty or past means now; {@code endsAt} empty means until ended.
     */
    public record CreateRuleRequest(UUID vendorId, UUID categoryId, @Min(0) @Max(5000) int rateBps, Instant startsAt, Instant endsAt,
                                    @Size(max = 300) String note) {
    }

    /** The range the platform allows this marketplace; every rate must be inside it. */
    public record RangeResponse(int minBps, int maxBps) {
    }

    public record RuleCreatedResponse(UUID id, UUID vendorId, UUID categoryId, int rateBps, Instant startsAt, Instant endsAt) {

        public static RuleCreatedResponse from(CommissionRule r) {
            return new RuleCreatedResponse(r.getId(), r.getVendorId(), r.getCategoryId(), r.getRateBps(), r.getStartsAt(), r.getEndsAt());
        }
    }
}
