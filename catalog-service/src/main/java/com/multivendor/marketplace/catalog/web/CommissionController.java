package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.commission.CommissionBounds;
import com.multivendor.marketplace.catalog.commission.CommissionService;
import com.multivendor.marketplace.catalog.query.CommissionQueryMapper;
import com.multivendor.marketplace.catalog.query.CommissionQueryMapper.RuleFilter;
import com.multivendor.marketplace.catalog.query.CommissionQueryMapper.RuleRow;
import com.multivendor.marketplace.catalog.web.dto.CommissionDtos.CreateRuleRequest;
import com.multivendor.marketplace.catalog.web.dto.CommissionDtos.RangeResponse;
import com.multivendor.marketplace.catalog.web.dto.CommissionDtos.RuleCreatedResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.time.Clock;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Commission rules (rates in basis points: 100 = 1%). At checkout the most specific rule in force applies: store and
 * category, then store, then category, then the whole marketplace; with none, the category's own rate. Each order
 * keeps the rate it was placed with. Every rate stays within the range the platform allows the marketplace.
 * ADMIN changes rules; FINANCE may read them.
 */
@Validated
@RestController
@RequestMapping("/api/v1/admin/catalog/commission-rules")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCE')")
public class CommissionController {

    private final CommissionService commissions;
    private final CommissionBounds bounds;
    private final CommissionQueryMapper queries;
    private final Clock clock;

    public CommissionController(CommissionService commissions, CommissionBounds bounds, CommissionQueryMapper queries, Clock clock) {
        this.commissions = commissions;
        this.bounds = bounds;
        this.queries = queries;
        this.clock = clock;
    }

    /** Rules, newest start first. Filter by store, category, or state (ACTIVE, UPCOMING, ENDED). ADMIN or FINANCE. */
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<PageResponse<RuleRow>> list(@RequestParam(required = false) UUID vendorId,
                                                   @RequestParam(required = false) UUID categoryId,
                                                   @RequestParam(required = false) @Pattern(regexp = "ACTIVE|UPCOMING|ENDED") String state,
                                                   @RequestParam(defaultValue = "0") @Min(0) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        RuleFilter filter = new RuleFilter(vendorId, categoryId, state, clock.instant());
        QueryPage query = QueryPage.of(PageRequest.of(page, size, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "startsAt")));
        return ApiResponse.ok(query.toResponse(queries.findRules(filter, query), queries.countRules(filter), r -> r), "Commission rules loaded.");
    }

    /** The range (basis points) the platform allows this marketplace: use it for the rate field's limits. ADMIN or FINANCE. */
    @GetMapping("/range")
    public ApiResponse<RangeResponse> range() {
        int[] range = bounds.range();
        return ApiResponse.ok(new RangeResponse(range[0], range[1]), "Commission range loaded.");
    }

    /**
     * Add a rule. 422 COMMISSION_OUT_OF_BOUNDS outside the allowed range; 409 COMMISSION_RULE_OVERLAPS when another
     * rule for exactly the same store and category covers part of the period (end that one first). ADMIN only.
     */
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<RuleCreatedResponse>> create(@Valid @RequestBody CreateRuleRequest body) {
        var rule = commissions.create(body.vendorId(), body.categoryId(), body.rateBps(), body.startsAt(), body.endsAt(), body.note());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(RuleCreatedResponse.from(rule), "Commission rule saved. It applies to orders placed from its start."));
    }

    /** End a rule now (a rule that has not started is withdrawn). Orders already placed keep their rate. ADMIN only. */
    @PostMapping("/{ruleId}/end")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> end(@PathVariable UUID ruleId) {
        return ApiResponse.ok(commissions.end(ruleId).isPresent() ? "Commission rule ended." : "Commission rule withdrawn before it started.");
    }
}
