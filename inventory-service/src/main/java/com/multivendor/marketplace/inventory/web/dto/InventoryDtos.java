package com.multivendor.marketplace.inventory.web.dto;

import com.multivendor.marketplace.inventory.reservation.ReservationService;
import com.multivendor.marketplace.inventory.stock.MovementType;
import com.multivendor.marketplace.inventory.stock.StockLevels;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class InventoryDtos {

    public static final String SAFE_TEXT = "^[^<>\\p{Cntrl}]*$";
    /** Order references from the order service, e.g. "2083/84-000123" (Nepal fiscal year), "RET-…" or "TRF-…". */
    public static final String REFERENCE = "^[A-Za-z0-9][A-Za-z0-9._:/-]{2,99}$";
    public static final int MAX_QUANTITY = 100_000;

    private InventoryDtos() {
    }

    public record MovementRequest(
            @NotNull MovementType type,
            @Min(-MAX_QUANTITY) @Max(MAX_QUANTITY) int quantity,
            @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String reason,
            UUID warehouseId) {
    }

    public record TransferRequest(@NotNull UUID fromWarehouseId, @NotNull UUID toWarehouseId, @Min(1) @Max(MAX_QUANTITY) int quantity,
                                  @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    /** transfer-service: may this store move these variants between these warehouses? */
    public record TransferCheckRequest(@NotNull UUID vendorId, @NotNull UUID fromWarehouseId, @NotNull UUID toWarehouseId,
                                       @NotEmpty @Size(max = 100) List<@NotNull UUID> variantIds) {
    }

    public record TransferLine(@NotNull UUID variantId, @Min(1) @Max(MAX_QUANTITY) int quantity) {
    }

    /**
     * @param actorId the team member who dispatched it, for the movement history
     * @param note    shown in each variant's movement history
     */
    public record TransferDispatchRequest(@NotNull UUID vendorId, @NotNull UUID fromWarehouseId, @NotNull UUID toWarehouseId,
                                          @NotNull UUID actorId, @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note,
                                          @NotEmpty @Size(max = 100) List<@Valid @NotNull TransferLine> lines) {
    }

    /** received: units that arrived in good condition; damaged: units that arrived damaged. Both 0 means the line was lost. */
    public record TransferArrival(@NotNull UUID variantId, @Min(0) @Max(MAX_QUANTITY) int received, @Min(0) @Max(MAX_QUANTITY) int damaged) {
    }

    public record TransferReceiveRequest(@NotNull UUID vendorId, @NotNull UUID toWarehouseId, @NotNull UUID actorId,
                                         @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note,
                                         @NotEmpty @Size(max = 100) List<@Valid @NotNull TransferArrival> lines) {
    }

    /** A warehouse, shop or pickup point. code: short and unique in the store, e.g. KTM-1 (stored in capitals). */
    public record WarehouseRequest(@NotBlank @Size(max = 80) @Pattern(regexp = SAFE_TEXT) String name,
                                   @NotBlank @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9-]{0,19}$") String code,
                                   @Size(max = 40) @Pattern(regexp = SAFE_TEXT) String province,
                                   @Size(max = 60) @Pattern(regexp = SAFE_TEXT) String district,
                                   @Size(max = 60) @Pattern(regexp = SAFE_TEXT) String city,
                                   @Size(max = 150) @Pattern(regexp = SAFE_TEXT) String area,
                                   @Pattern(regexp = "^(\\+?[0-9]{7,15})?$") String phone,
                                   @jakarta.validation.constraints.DecimalMin("-90") @jakarta.validation.constraints.DecimalMax("90")
                                   @jakarta.validation.constraints.Digits(integer = 2, fraction = 6) java.math.BigDecimal latitude,
                                   @jakarta.validation.constraints.DecimalMin("-180") @jakarta.validation.constraints.DecimalMax("180")
                                   @jakarta.validation.constraints.Digits(integer = 3, fraction = 6) java.math.BigDecimal longitude) {
    }

    public record ThresholdRequest(@Min(0) @Max(MAX_QUANTITY) int threshold) {
    }

    public record StockLevelsResponse(UUID variantId, String sku, int physical, int reserved, int available, int damaged,
                                      int lowStockThreshold) {

        public static StockLevelsResponse from(StockLevels s) {
            return new StockLevelsResponse(s.variantId(), s.sku(), s.physical(), s.reserved(), s.available(), s.damaged(),
                    s.lowStockThreshold());
        }
    }

    public record ReservationLineRequest(@NotNull UUID variantId, @Min(1) @Max(1000) int quantity) {
    }

    /**
     * @param expiresAt when an unpaid hold is released automatically (guide 5.4: prepaid orders, 24 hours);
     *                  null for orders that do not expire, such as cash on delivery
     */
    public record ReserveRequest(
            @NotBlank @Pattern(regexp = REFERENCE) String reference,
            @Future Instant expiresAt,
            @NotEmpty @Size(max = 100) List<@Valid @NotNull ReservationLineRequest> lines) {

        public List<ReservationService.Line> toLines() {
            return lines.stream().map(l -> new ReservationService.Line(l.variantId(), l.quantity())).toList();
        }
    }

    public record ReleaseRequest(Set<@NotNull UUID> variantIds,
                                 @NotBlank @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    public record DispatchRequest(@NotEmpty @Size(max = 100) Set<@NotNull UUID> variantIds) {
    }

    public record ReturnRequest(
            @NotBlank @Pattern(regexp = REFERENCE) String reference,
            @NotNull UUID variantId,
            @Min(1) @Max(1000) int quantity,
            @NotNull Boolean resaleable) {
    }
}
