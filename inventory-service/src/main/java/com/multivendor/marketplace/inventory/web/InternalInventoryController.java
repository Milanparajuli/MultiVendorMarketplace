package com.multivendor.marketplace.inventory.web;

import org.springframework.web.bind.annotation.ResponseStatus;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.inventory.InventoryErrorCode;
import com.multivendor.marketplace.inventory.query.InventoryQueryService;
import com.multivendor.marketplace.inventory.query.InventoryRows.AvailabilityRow;
import com.multivendor.marketplace.inventory.reservation.ReservationService;
import com.multivendor.marketplace.inventory.reservation.ReservationService.Reservation;
import com.multivendor.marketplace.inventory.stock.ReturnService;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.DispatchRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.ReleaseRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.ReserveRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.ReturnRequest;
import com.multivendor.marketplace.inventory.web.dto.InventoryDtos.StockLevelsResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Stock operations for the order and returns flows. Not routed by the gateway. Reservations need scope
 * {@code inventory.reserve}; availability needs {@code inventory.read}. Every write is idempotent on its reference.
 */
@Validated
@RestController
@RequestMapping("/internal/v1")
@RequiredArgsConstructor
public class InternalInventoryController {

    /** Longest hold an order may ask for. */
    private static final Duration MAX_HOLD = Duration.ofDays(7);

    private final ReservationService reservations;
    private final ReturnService returns;
    private final InventoryQueryService queries;
    private final com.multivendor.marketplace.inventory.warehouse.WarehouseService warehouses;
    private final Clock clock;

    /** Hold stock for an order, all lines or none. Idempotent on reference. Optional expiresAt (at most 7 days) releases an unpaid hold automatically. INSUFFICIENT_STOCK lists each short line. Scope inventory.reserve. */
    @PostMapping("/reservations")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ResponseEntity<ApiResponse<Reservation>> reserve(@Valid @RequestBody ReserveRequest body) {
        if (body.expiresAt() != null && body.expiresAt().isAfter(clock.instant().plus(MAX_HOLD))) {
            throw BusinessException.invalidField("expiresAt", "Max", "must be within 7 days");
        }
        Set<UUID> distinct = new LinkedHashSet<>();
        for (int i = 0; i < body.lines().size(); i++) {
            if (!distinct.add(body.lines().get(i).variantId())) {
                throw BusinessException.invalidField("lines[" + i + "].variantId", "Duplicate", "appears more than once");
            }
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(reservations.reserve(body.reference(), body.expiresAt(), body.toLines()), "Stock reserved."));
    }

    /** A reservation and the status of each line. Scope inventory.reserve. */
    @GetMapping("/reservations/{reference}")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> get(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference) {
        return ApiResponse.ok(reservations.find(reference)
                .orElseThrow(() -> new BusinessException(InventoryErrorCode.RESERVATION_NOT_FOUND)), "Reservation loaded.");
    }

    /** The order is paid or cash on delivery: the hold no longer expires. Scope inventory.reserve. */
    @PostMapping("/reservations/{reference}/confirm")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> confirm(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference) {
        return ApiResponse.ok(reservations.confirm(reference), "Reservation confirmed; it will no longer expire.");
    }

    /**
     * Hold the stock longer, until {@code until} (a payment is being verified). Never shortens a hold; 409
     * RESERVATION_EXPIRED if it has ended. Idempotent. Scope inventory.reserve.
     */
    @PostMapping("/reservations/{reference}/extend")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> extend(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                                           @Valid @RequestBody ExtendRequest body) {
        return ApiResponse.ok(reservations.extend(reference, body.until()), "Reservation extended.");
    }

    /**
     * The same as {@code /reservations/{reference}/extend}, with the reference in the body: order numbers contain "/"
     * (2083/84-000123), which a path cannot carry. Scope inventory.reserve.
     */
    @PostMapping("/reservations/extend")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> extendByBody(@Valid @RequestBody ExtendHold body) {
        return ApiResponse.ok(reservations.extend(body.reference(), body.until()), "Reservation extended.");
    }

    public record ExtendHold(@jakarta.validation.constraints.NotBlank @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                             @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Future java.time.Instant until) {
    }

    /** @param until when the hold ends now; at most 30 days ahead */
    public record ExtendRequest(@jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Future java.time.Instant until) {
    }

    /** Release held lines (all when variantIds is empty): the order or part of it was cancelled before dispatch. Idempotent. Scope inventory.reserve. */
    @PostMapping("/reservations/{reference}/release")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> release(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                                            @Valid @RequestBody ReleaseRequest body) {
        Set<UUID> ids = body.variantIds() == null ? Set.of() : body.variantIds();
        return ApiResponse.ok(reservations.release(reference, ids, body.reason().strip()), "Reserved stock released.");
    }

    /** Record that the listed lines were shipped: physical and reserved stock both go down. Idempotent. Scope inventory.reserve. */
    @PostMapping("/reservations/{reference}/dispatch")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<Reservation> dispatch(@PathVariable @Pattern(regexp = InventoryDtos.REFERENCE) String reference,
                                             @Valid @RequestBody DispatchRequest body) {
        return ApiResponse.ok(reservations.dispatch(reference, body.variantIds()), "Dispatch recorded.");
    }

    /** Record an inspected return: resaleable units go back on sale, damaged units are recorded and never sold. Each reference and variant is counted once. Scope inventory.reserve. */
    @PostMapping("/returns")
    @PreAuthorize("hasAuthority('SCOPE_inventory.reserve')")
    public ApiResponse<StockLevelsResponse> recordReturn(@Valid @RequestBody ReturnRequest body) {
        var levels = returns.recordReturn(body.reference(), body.variantId(), body.quantity(), body.resaleable());
        return ApiResponse.ok(StockLevelsResponse.from(levels),
                body.resaleable() ? "Returned units are back on sale." : "Returned units recorded as damaged.");
    }

    /** Each store's pickup point on the map, for delivery priced by distance. Scope inventory.read. */
    @GetMapping("/pickup-points")
    @PreAuthorize("hasAuthority('SCOPE_inventory.read')")
    public ApiResponse<List<com.multivendor.marketplace.inventory.warehouse.WarehouseService.PickupPoint>> pickupPoints(
            @RequestParam @NotEmpty @Size(max = 50) List<UUID> vendorIds) {
        return ApiResponse.ok(warehouses.pickupPoints(new LinkedHashSet<>(vendorIds)), "Pickup points loaded.");
    }

    /** Available units (physical minus reserved) for up to 100 variants. Scope inventory.read. */
    @GetMapping("/stock")
    @PreAuthorize("hasAuthority('SCOPE_inventory.read')")
    public ApiResponse<List<AvailabilityRow>> availability(@RequestParam @NotEmpty @Size(max = 100) List<UUID> variantIds) {
        return ApiResponse.ok(queries.availability(new LinkedHashSet<>(variantIds)), "Availability loaded.");
    }
}
