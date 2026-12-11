package com.multivendor.marketplace.transfer.transfer;

import com.multivendor.marketplace.shared.kernel.client.InternalResponses;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.transfer.TransferErrorCode;
import com.multivendor.marketplace.transfer.client.InventoryClient;
import com.multivendor.marketplace.transfer.transfer.Transfer.Arrival;
import com.multivendor.marketplace.transfer.transfer.Transfer.Route;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A store's transfers between its warehouses. Needs MANAGE_INVENTORY, checked with vendor-service before any
 * transaction opens. Stock moves in inventory-service: the status is claimed first (DISPATCHING, RECEIVING), then
 * inventory is called outside any transaction, then the outcome is recorded. A refusal (4xx) puts the status back; a
 * call that got no answer leaves it claimed, and sending the same request again completes it (inventory is idempotent
 * on the transfer number).
 */
@Service
public class TransferService {

    public static final String PERMISSION = "MANAGE_TRANSFERS";
    public static final String VIEW = "VIEW_TRANSFERS";
    public static final String RECEIVE = "RECEIVE_TRANSFERS";

    private final TransferRepository transfers;
    private final TransferHistory history;
    private final InventoryClient inventory;
    private final VendorAccess access;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public TransferService(TransferRepository transfers, TransferHistory history, InventoryClient inventory, VendorAccess access,
                           AuditTrail audit, Clock clock, PlatformTransactionManager transactionManager) {
        this.transfers = transfers;
        this.history = history;
        this.inventory = inventory;
        this.access = access;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * Drafts a transfer. requestId identifies this create action: the same id again (double click, retry, two requests
     * at once) returns the transfer it created, never a second one.
     */
    public Created create(UUID vendorId, UUID requestId, Draft draft) {
        UUID actor = access.require(vendorId, PERMISSION);
        Optional<Transfer> existing = tx.execute(status -> transfers.findByVendorIdAndRequestId(vendorId, requestId));
        if (existing.isPresent()) {
            return new Created(existing.get(), false);
        }
        Prepared prepared = prepare(vendorId, draft);
        try {
            return new Created(tx.execute(status -> {
                Transfer transfer = new Transfer(vendorId, requestId, com.multivendor.marketplace.shared.kernel.time.FiscalReference.next(clock, transfers::existsByNumber), prepared.route(),
                        draft.note(), actor, prepared.lines());
                transfers.saveAndFlush(transfer);
                history.record(transfer, null, actor, null);
                audit.record("TRANSFER_CREATED", "TRANSFER", transfer.getId(), Map.of("number", transfer.getNumber(),
                        "lines", prepared.lines().size()));
                return transfer;
            }), true);
        } catch (DataIntegrityViolationException race) {
            // The same request committed first in parallel: answer with its transfer.
            return tx.execute(status -> transfers.findByVendorIdAndRequestId(vendorId, requestId)
                    .map(t -> new Created(t, false)).orElseThrow(() -> race));
        }
    }

    /** Replaces the warehouses, note and lines of a draft. */
    public Transfer edit(UUID vendorId, UUID transferId, Draft draft) {
        access.require(vendorId, PERMISSION);
        // Fail before asking inventory; edit() checks again inside the transaction.
        if (tx.execute(status -> own(vendorId, transferId)).getStatus() != TransferStatus.DRAFT) {
            throw new BusinessException(TransferErrorCode.INVALID_STATUS_TRANSITION);
        }
        Prepared prepared = prepare(vendorId, draft);
        return tx.execute(status -> {
            Transfer transfer = own(vendorId, transferId);
            transfer.edit(prepared.route(), draft.note(), prepared.lines());
            transfers.saveAndFlush(transfer);
            audit.record("TRANSFER_EDITED", "TRANSFER", transferId, Map.of("lines", prepared.lines().size()));
            return transfer;
        });
    }

    /** Sends the units: they leave the source warehouse and are in transit. Also the retry of an unanswered dispatch. */
    public Transfer dispatch(UUID vendorId, UUID transferId) {
        UUID actor = access.require(vendorId, PERMISSION);
        Transfer claimed = tx.execute(status -> {
            Transfer transfer = own(vendorId, transferId);
            if (transfer.startDispatch()) {
                history.record(transfer, TransferStatus.DRAFT, actor, null);
            }
            return transfers.saveAndFlush(transfer);
        });
        try {
            InternalResponses.data(inventory.dispatch(claimed.getNumber(), new InventoryClient.DispatchRequest(vendorId,
                    claimed.getFromWarehouseId(), claimed.getToWarehouseId(), actor, transferNote(claimed),
                    claimed.getLines().stream().map(l -> new InventoryClient.Line(l.getVariantId(), l.getQuantity())).toList())));
        } catch (BusinessException ex) {
            if (refused(ex)) {
                settle(vendorId, transferId, TransferStatus.DISPATCHING, t -> {
                    t.dispatchRefused();
                    history.record(t, TransferStatus.DISPATCHING, actor, ex.getErrorCode().code());
                });
            }
            throw ex;
        }
        return settle(vendorId, transferId, TransferStatus.DISPATCHING, t -> {
            t.dispatched(actor, clock.instant());
            history.record(t, TransferStatus.DISPATCHING, actor, null);
            audit.record("TRANSFER_DISPATCHED", "TRANSFER", transferId, Map.of("number", t.getNumber()));
        });
    }

    /**
     * Records what arrived: every line once, received + damaged at most what was sent; the rest went missing.
     * Also the retry of an unanswered receipt, with the same numbers.
     */
    public Transfer receive(UUID vendorId, UUID transferId, List<ArrivalLine> arrivals, String note) {
        UUID actor = access.require(vendorId, RECEIVE);
        Transfer claimed = tx.execute(status -> {
            Transfer transfer = own(vendorId, transferId);
            if (transfer.startReceipt(arrivals(transfer, arrivals), note)) {
                history.record(transfer, TransferStatus.IN_TRANSIT, actor, null);
            }
            return transfers.saveAndFlush(transfer);
        });
        try {
            InternalResponses.data(inventory.receive(claimed.getNumber(), new InventoryClient.ReceiveRequest(vendorId,
                    claimed.getToWarehouseId(), actor, transferNote(claimed), claimed.getLines().stream()
                    .map(l -> new InventoryClient.Arrival(l.getVariantId(), l.getReceived(), l.getDamaged())).toList())));
        } catch (BusinessException ex) {
            if (refused(ex)) {
                settle(vendorId, transferId, TransferStatus.RECEIVING, t -> {
                    t.receiptRefused();
                    history.record(t, TransferStatus.RECEIVING, actor, ex.getErrorCode().code());
                });
            }
            throw ex;
        }
        return settle(vendorId, transferId, TransferStatus.RECEIVING, t -> {
            t.received(actor, clock.instant());
            history.record(t, TransferStatus.RECEIVING, actor, null);
            int missing = t.getLines().stream().mapToInt(TransferLine::getMissing).sum();
            int damaged = t.getLines().stream().mapToInt(TransferLine::getDamaged).sum();
            audit.record("TRANSFER_RECEIVED", "TRANSFER", transferId, Map.of("number", t.getNumber(), "damaged", damaged, "missing", missing));
        });
    }

    /** Cancels a draft; nothing has moved yet. */
    public Transfer cancel(UUID vendorId, UUID transferId, String reason) {
        UUID actor = access.require(vendorId, PERMISSION);
        return tx.execute(status -> {
            Transfer transfer = own(vendorId, transferId);
            TransferStatus before = transfer.getStatus();
            transfer.cancel(actor, reason, clock.instant());
            history.record(transfer, before, actor, reason);
            audit.record("TRANSFER_CANCELLED", "TRANSFER", transferId, Map.of("reason", reason));
            return transfers.saveAndFlush(transfer);
        });
    }

    public Transfer get(UUID vendorId, UUID transferId) {
        access.require(vendorId, VIEW);
        return tx.execute(status -> own(vendorId, transferId));
    }

    private Prepared prepare(UUID vendorId, Draft draft) {
        if (draft.fromWarehouseId().equals(draft.toWarehouseId())) {
            throw new BusinessException(TransferErrorCode.SAME_WAREHOUSE);
        }
        Map<UUID, Integer> quantities = new LinkedHashMap<>();
        for (int i = 0; i < draft.lines().size(); i++) {
            DraftLine line = draft.lines().get(i);
            if (quantities.put(line.variantId(), line.quantity()) != null) {
                throw BusinessException.invalidField("lines[" + i + "].variantId", "Duplicate", "appears more than once");
            }
        }
        InventoryClient.Check check = InternalResponses.data(inventory.check(new InventoryClient.CheckRequest(vendorId,
                draft.fromWarehouseId(), draft.toWarehouseId(), List.copyOf(quantities.keySet()))));
        Map<UUID, InventoryClient.Item> items = check.items().stream()
                .collect(Collectors.toMap(InventoryClient.Item::variantId, Function.identity()));
        List<TransferLine> lines = quantities.entrySet().stream().map(e -> {
            InventoryClient.Item item = items.get(e.getKey());
            return new TransferLine(item.variantId(), item.productId(), item.sku(), e.getValue());
        }).toList();
        Route route = new Route(check.from().id(), check.from().name(), check.from().code(),
                check.to().id(), check.to().name(), check.to().code());
        return new Prepared(route, lines);
    }

    private static Map<UUID, Arrival> arrivals(Transfer transfer, List<ArrivalLine> lines) {
        Map<UUID, Integer> sent = transfer.getLines().stream().collect(Collectors.toMap(TransferLine::getVariantId, TransferLine::getQuantity));
        Map<UUID, Arrival> arrivals = new HashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            ArrivalLine line = lines.get(i);
            Integer quantity = sent.get(line.variantId());
            if (quantity == null || arrivals.put(line.variantId(), new Arrival(line.received(), line.damaged())) != null) {
                throw new BusinessException(TransferErrorCode.RECEIPT_LINES_MISMATCH);
            }
            if (line.received() + line.damaged() > quantity) {
                throw BusinessException.invalidField("lines[" + i + "].received", "Max",
                        "received and damaged together must not exceed the " + quantity + " units sent");
            }
        }
        if (arrivals.size() != sent.size()) {
            throw new BusinessException(TransferErrorCode.RECEIPT_LINES_MISMATCH);
        }
        return arrivals;
    }

    /** Applies the outcome of an inventory call, unless another request already did (the transfer has moved on). */
    private Transfer settle(UUID vendorId, UUID transferId, TransferStatus expected, java.util.function.Consumer<Transfer> change) {
        return tx.execute(status -> {
            Transfer transfer = own(vendorId, transferId);
            if (transfer.getStatus() == expected) {
                change.accept(transfer);
                transfers.saveAndFlush(transfer);
            }
            return transfer;
        });
    }

    /** A 4xx from inventory means it changed nothing; anything else (no answer, 5xx) may have been applied. */
    private static boolean refused(BusinessException ex) {
        return ex.getErrorCode().httpStatus().is4xxClientError();
    }

    private static String transferNote(Transfer transfer) {
        return "Transfer " + transfer.getNumber() + ": " + transfer.getFromWarehouseCode() + " to " + transfer.getToWarehouseCode();
    }

    private Transfer own(UUID vendorId, UUID transferId) {
        return transfers.findByIdAndVendorId(transferId, vendorId)
                .orElseThrow(() -> new BusinessException(TransferErrorCode.TRANSFER_NOT_FOUND));
    }

    /** created: false when the same requestId had already created it. */
    public record Created(Transfer transfer, boolean created) {
    }

    public record DraftLine(UUID variantId, int quantity) {
    }

    public record Draft(UUID fromWarehouseId, UUID toWarehouseId, String note, List<DraftLine> lines) {
    }

    public record ArrivalLine(UUID variantId, int received, int damaged) {
    }

    private record Prepared(Route route, List<TransferLine> lines) {
    }
}
