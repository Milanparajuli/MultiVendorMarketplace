package com.multivendor.marketplace.transfer.web.dto;

import com.multivendor.marketplace.transfer.query.TransferRows.StatusHistoryRow;
import com.multivendor.marketplace.transfer.transfer.Transfer;
import com.multivendor.marketplace.transfer.transfer.TransferLine;
import com.multivendor.marketplace.transfer.transfer.TransferService;
import com.multivendor.marketplace.transfer.transfer.TransferStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TransferDtos {

    public static final String SAFE_TEXT = "^[^<>\\p{Cntrl}]*$";
    public static final int MAX_LINES = 100;
    public static final int MAX_QUANTITY = 100_000;

    private TransferDtos() {
    }

    public record LineRequest(@NotNull UUID variantId, @Min(1) @Max(MAX_QUANTITY) int quantity) {
    }

    /**
     * A new draft. requestId: a new random UUID per create action, the same one when retrying it; a repeat returns
     * the transfer already created.
     */
    public record CreateTransferRequest(@NotNull UUID requestId, @NotNull @Valid TransferRequest transfer) {
    }

    /** A draft: two different warehouses of the store and up to 100 variants, each once. */
    public record TransferRequest(@NotNull UUID fromWarehouseId, @NotNull UUID toWarehouseId,
                                  @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note,
                                  @NotEmpty @Size(max = MAX_LINES) List<@Valid @NotNull LineRequest> lines) {

        public TransferService.Draft toDraft() {
            return new TransferService.Draft(fromWarehouseId, toWarehouseId, note == null || note.isBlank() ? null : note.strip(),
                    lines.stream().map(l -> new TransferService.DraftLine(l.variantId(), l.quantity())).toList());
        }
    }

    /** received: units in good condition; damaged: units that arrived damaged. What is left of the line went missing. */
    public record ArrivalRequest(@NotNull UUID variantId, @Min(0) @Max(MAX_QUANTITY) int received, @Min(0) @Max(MAX_QUANTITY) int damaged) {
    }

    /** What arrived, for every line of the transfer exactly once. */
    public record ReceiveRequest(@NotEmpty @Size(max = MAX_LINES) List<@Valid @NotNull ArrivalRequest> lines,
                                 @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String note) {

        public List<TransferService.ArrivalLine> toArrivals() {
            return lines.stream().map(l -> new TransferService.ArrivalLine(l.variantId(), l.received(), l.damaged())).toList();
        }

        public String cleanNote() {
            return note == null || note.isBlank() ? null : note.strip();
        }
    }

    public record CancelRequest(@NotBlank @Size(max = 500) @Pattern(regexp = SAFE_TEXT) String reason) {
    }

    public record WarehouseResponse(UUID id, String name, String code) {
    }

    /** received, damaged and missing are null until the transfer is received. */
    public record LineResponse(UUID variantId, UUID productId, String sku, int quantity, Integer received, Integer damaged,
                               Integer missing) {

        static LineResponse from(TransferLine l) {
            return new LineResponse(l.getVariantId(), l.getProductId(), l.getSku(), l.getQuantity(), l.getReceived(), l.getDamaged(),
                    l.getMissing());
        }
    }

    /**
     * A transfer with its lines and status history. units: sent; received/damaged/missing: totals once received.
     * DISPATCHING or RECEIVING means the stock call did not finish: send the same dispatch or receipt again.
     */
    public record TransferResponse(UUID id, String number, TransferStatus status, WarehouseResponse from, WarehouseResponse to,
                                   String note, List<LineResponse> lines, int units, Integer received, Integer damaged,
                                   Integer missing, UUID createdBy, Instant createdAt, UUID dispatchedBy, Instant dispatchedAt,
                                   UUID receivedBy, Instant receivedAt, String receiptNote, UUID cancelledBy, Instant cancelledAt,
                                   String cancelReason, List<StatusHistoryRow> history) {

        public static TransferResponse from(Transfer t, List<StatusHistoryRow> history) {
            List<LineResponse> lines = t.getLines().stream().map(LineResponse::from).toList();
            boolean arrived = lines.stream().allMatch(l -> l.received() != null);
            return new TransferResponse(t.getId(), t.getNumber(), t.getStatus(),
                    new WarehouseResponse(t.getFromWarehouseId(), t.getFromWarehouseName(), t.getFromWarehouseCode()),
                    new WarehouseResponse(t.getToWarehouseId(), t.getToWarehouseName(), t.getToWarehouseCode()),
                    t.getNote(), lines, lines.stream().mapToInt(LineResponse::quantity).sum(),
                    arrived ? lines.stream().mapToInt(LineResponse::received).sum() : null,
                    arrived ? lines.stream().mapToInt(LineResponse::damaged).sum() : null,
                    arrived ? lines.stream().mapToInt(LineResponse::missing).sum() : null,
                    t.getCreatedBy(), t.getCreatedAt(), t.getDispatchedBy(), t.getDispatchedAt(), t.getReceivedBy(), t.getReceivedAt(),
                    t.getReceiptNote(), t.getCancelledBy(), t.getCancelledAt(), t.getCancelReason(), history);
        }
    }
}
