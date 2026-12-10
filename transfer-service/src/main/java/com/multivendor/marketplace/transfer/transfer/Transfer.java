package com.multivendor.marketplace.transfer.transfer;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.BaseEntity;
import com.multivendor.marketplace.transfer.TransferErrorCode;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Stock moving from one of a store's warehouses to another. Warehouse names and codes are copied when the transfer is
 * prepared, so the record still reads correctly after a warehouse is renamed. Only a draft can be changed or cancelled.
 */
@Entity
@Table(name = "transfers")
public class Transfer extends BaseEntity {

    @Column(name = "vendor_id", nullable = false, updatable = false)
    private UUID vendorId;

    @Column(nullable = false, length = 20, updatable = false)
    private String number;

    @Column(name = "from_warehouse_id", nullable = false)
    private UUID fromWarehouseId;

    @Column(name = "from_warehouse_name", nullable = false, length = 80)
    private String fromWarehouseName;

    @Column(name = "from_warehouse_code", nullable = false, length = 20)
    private String fromWarehouseCode;

    @Column(name = "to_warehouse_id", nullable = false)
    private UUID toWarehouseId;

    @Column(name = "to_warehouse_name", nullable = false, length = 80)
    private String toWarehouseName;

    @Column(name = "to_warehouse_code", nullable = false, length = 20)
    private String toWarehouseCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransferStatus status = TransferStatus.DRAFT;

    @Column(length = 500)
    private String note;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "request_id", updatable = false)
    private UUID requestId;

    @Column(name = "dispatched_at")
    private Instant dispatchedAt;

    @Column(name = "dispatched_by")
    private UUID dispatchedBy;

    @Column(name = "received_at")
    private Instant receivedAt;

    @Column(name = "received_by")
    private UUID receivedBy;

    @Column(name = "receipt_note", length = 500)
    private String receiptNote;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private UUID cancelledBy;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "transfer_lines", joinColumns = @JoinColumn(name = "transfer_id"))
    @OrderColumn(name = "position")
    private List<TransferLine> lines = new ArrayList<>();

    protected Transfer() {
    }

    public Transfer(UUID vendorId, UUID requestId, String number, Route route, String note, UUID createdBy, List<TransferLine> lines) {
        this.vendorId = vendorId;
        this.requestId = requestId;
        this.number = number;
        this.createdBy = createdBy;
        setDraft(route, note, lines);
    }

    /** Replaces warehouses, note and lines of a draft. */
    public void edit(Route route, String note, List<TransferLine> lines) {
        require(TransferStatus.DRAFT);
        setDraft(route, note, lines);
    }

    /** Claims the dispatch. False when a dispatch is already under way: this call is its retry. */
    public boolean startDispatch() {
        if (status == TransferStatus.DISPATCHING) {
            return false;
        }
        moveTo(TransferStatus.DISPATCHING);
        return true;
    }

    public void dispatchRefused() {
        moveTo(TransferStatus.DRAFT);
    }

    public void dispatched(UUID by, Instant at) {
        moveTo(TransferStatus.IN_TRANSIT);
        dispatchedBy = by;
        dispatchedAt = at;
    }

    /**
     * Claims the receipt with what arrived per variant. While a receipt is under way only the same numbers may be
     * sent again (its retry); returns false then.
     */
    public boolean startReceipt(Map<UUID, Arrival> arrivals, String note) {
        if (status == TransferStatus.RECEIVING) {
            boolean same = lines.stream().allMatch(l -> new Arrival(l.getReceived(), l.getDamaged()).equals(arrivals.get(l.getVariantId())));
            if (!same) {
                throw new BusinessException(TransferErrorCode.RECEIPT_IN_PROGRESS);
            }
            return false;
        }
        moveTo(TransferStatus.RECEIVING);
        lines.forEach(l -> {
            Arrival a = arrivals.get(l.getVariantId());
            l.arrived(a.received(), a.damaged());
        });
        receiptNote = note;
        return true;
    }

    public void receiptRefused() {
        moveTo(TransferStatus.IN_TRANSIT);
        lines.forEach(TransferLine::clearArrival);
        receiptNote = null;
    }

    public void received(UUID by, Instant at) {
        moveTo(TransferStatus.RECEIVED);
        receivedBy = by;
        receivedAt = at;
    }

    public void cancel(UUID by, String reason, Instant at) {
        moveTo(TransferStatus.CANCELLED);
        cancelledBy = by;
        cancelReason = reason;
        cancelledAt = at;
    }

    private void setDraft(Route route, String note, List<TransferLine> lines) {
        this.fromWarehouseId = route.fromId();
        this.fromWarehouseName = route.fromName();
        this.fromWarehouseCode = route.fromCode();
        this.toWarehouseId = route.toId();
        this.toWarehouseName = route.toName();
        this.toWarehouseCode = route.toCode();
        this.note = note;
        this.lines.clear();
        this.lines.addAll(lines);
    }

    private void require(TransferStatus expected) {
        if (status != expected) {
            throw new BusinessException(TransferErrorCode.INVALID_STATUS_TRANSITION);
        }
    }

    private void moveTo(TransferStatus target) {
        if (!status.canMoveTo(target)) {
            throw new BusinessException(TransferErrorCode.INVALID_STATUS_TRANSITION);
        }
        status = target;
    }

    /** The two warehouses, as inventory-service named them when the transfer was prepared. */
    public record Route(UUID fromId, String fromName, String fromCode, UUID toId, String toName, String toCode) {
    }

    /** received: units in good condition; damaged: units that arrived damaged. */
    public record Arrival(Integer received, Integer damaged) {
        public Arrival {
            Objects.requireNonNull(received);
            Objects.requireNonNull(damaged);
        }

        public int total() {
            return received + damaged;
        }
    }

    public UUID getVendorId() {
        return vendorId;
    }

    public String getNumber() {
        return number;
    }

    public UUID getFromWarehouseId() {
        return fromWarehouseId;
    }

    public String getFromWarehouseName() {
        return fromWarehouseName;
    }

    public String getFromWarehouseCode() {
        return fromWarehouseCode;
    }

    public UUID getToWarehouseId() {
        return toWarehouseId;
    }

    public String getToWarehouseName() {
        return toWarehouseName;
    }

    public String getToWarehouseCode() {
        return toWarehouseCode;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public String getNote() {
        return note;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getDispatchedAt() {
        return dispatchedAt;
    }

    public UUID getDispatchedBy() {
        return dispatchedBy;
    }

    public Instant getReceivedAt() {
        return receivedAt;
    }

    public UUID getReceivedBy() {
        return receivedBy;
    }

    public String getReceiptNote() {
        return receiptNote;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public UUID getCancelledBy() {
        return cancelledBy;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public List<TransferLine> getLines() {
        return List.copyOf(lines);
    }
}
