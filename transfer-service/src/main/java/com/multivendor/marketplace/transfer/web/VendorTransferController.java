package com.multivendor.marketplace.transfer.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.PageResponse;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import com.multivendor.marketplace.shared.persistence.Pages;
import com.multivendor.marketplace.shared.persistence.QueryPage;
import com.multivendor.marketplace.transfer.query.TransferQueryService;
import com.multivendor.marketplace.transfer.query.TransferRows.TransferSummaryRow;
import com.multivendor.marketplace.transfer.transfer.Transfer;
import com.multivendor.marketplace.transfer.transfer.TransferService;
import com.multivendor.marketplace.transfer.transfer.TransferStatus;
import com.multivendor.marketplace.transfer.web.dto.TransferDtos.CancelRequest;
import com.multivendor.marketplace.transfer.web.dto.TransferDtos.CreateTransferRequest;
import com.multivendor.marketplace.transfer.web.dto.TransferDtos.ReceiveRequest;
import com.multivendor.marketplace.transfer.web.dto.TransferDtos.TransferRequest;
import com.multivendor.marketplace.transfer.web.dto.TransferDtos.TransferResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * Moving stock between a store's warehouses: prepare a draft, dispatch it (the units leave the source and are not
 * sellable while in transit), then record what arrived (good units go on sale at the destination, damaged ones are
 * recorded as damaged, the rest as missing). Every operation needs the MANAGE_INVENTORY permission in the store.
 */
@Validated
@RestController
@RequestMapping("/api/v1/transfers/vendors/{vendorId}")
@RequiredArgsConstructor
public class VendorTransferController {

    private static final Set<String> SORTABLE = Set.of("createdAt", "number", "dispatchedAt");

    private final TransferService transfers;
    private final TransferQueryService queries;
    private final VendorAccess access;

    /** The store's transfers, newest first; filter by status, by a warehouse at either end, or by number. Paged. Needs MANAGE_INVENTORY. */
    @GetMapping
    public ApiResponse<PageResponse<TransferSummaryRow>> list(@PathVariable UUID vendorId,
                                                               @RequestParam(required = false) TransferStatus status,
                                                               @RequestParam(required = false) UUID warehouseId,
                                                               @RequestParam(required = false) @Size(max = 20) String q,
                                                               @RequestParam(defaultValue = "0") int page,
                                                               @RequestParam(defaultValue = "20") int size,
                                                               @RequestParam(required = false) String sort) {
        access.require(vendorId, TransferService.PERMISSION);
        var pageable = Pages.request(page, size, sort, SORTABLE, Sort.by(Sort.Direction.DESC, "createdAt"));
        return ApiResponse.ok(queries.search(vendorId, status, warehouseId, q, QueryPage.of(pageable)), "Transfers loaded.");
    }

    /**
     * Prepare a draft transfer between two of the store's open warehouses; no stock moves yet. Idempotent on requestId:
     * sending the same one again answers 200 with the transfer it created. Needs MANAGE_INVENTORY.
     */
    @PostMapping
    public ResponseEntity<ApiResponse<TransferResponse>> create(@PathVariable UUID vendorId, @Valid @RequestBody CreateTransferRequest body) {
        TransferService.Created result = transfers.create(vendorId, body.requestId(), body.transfer().toDraft());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(response(result.transfer()), result.created() ? "Transfer drafted." : "Transfer already drafted."));
    }

    /** One transfer with its lines and status history. Needs MANAGE_INVENTORY. */
    @GetMapping("/{transferId}")
    public ApiResponse<TransferResponse> get(@PathVariable UUID vendorId, @PathVariable UUID transferId) {
        return ApiResponse.ok(response(transfers.get(vendorId, transferId)), "Transfer loaded.");
    }

    /** Replace the warehouses, note and lines of a draft. Needs MANAGE_INVENTORY. */
    @PutMapping("/{transferId}")
    public ApiResponse<TransferResponse> edit(@PathVariable UUID vendorId, @PathVariable UUID transferId,
                                              @Valid @RequestBody TransferRequest body) {
        return ApiResponse.ok(response(transfers.edit(vendorId, transferId, body.toDraft())), "Transfer updated.");
    }

    /**
     * Send a draft: every line leaves the source warehouse, or none does (TRANSFER_STOCK_SHORT names each line the
     * warehouse cannot cover; units held for orders cannot be sent). If the answer is lost the transfer stays
     * DISPATCHING; call this again to finish it. Needs MANAGE_INVENTORY.
     */
    @PostMapping("/{transferId}/dispatch")
    public ApiResponse<TransferResponse> dispatch(@PathVariable UUID vendorId, @PathVariable UUID transferId) {
        return ApiResponse.ok(response(transfers.dispatch(vendorId, transferId)), "Transfer dispatched.");
    }

    /**
     * Record what arrived at the destination, for every line: good units go on sale there, damaged ones are recorded as
     * damaged, the rest as missing. If the answer is lost the transfer stays RECEIVING; send the same numbers again to
     * finish it. Needs MANAGE_INVENTORY.
     */
    @PostMapping("/{transferId}/receive")
    public ApiResponse<TransferResponse> receive(@PathVariable UUID vendorId, @PathVariable UUID transferId,
                                                 @Valid @RequestBody ReceiveRequest body) {
        return ApiResponse.ok(response(transfers.receive(vendorId, transferId, body.toArrivals(), body.cleanNote())), "Transfer received.");
    }

    /** Cancel a draft (nothing has moved). A dispatched transfer cannot be cancelled: receive it. Needs MANAGE_INVENTORY. */
    @PostMapping("/{transferId}/cancel")
    public ApiResponse<TransferResponse> cancel(@PathVariable UUID vendorId, @PathVariable UUID transferId,
                                                @Valid @RequestBody CancelRequest body) {
        return ApiResponse.ok(response(transfers.cancel(vendorId, transferId, body.reason().strip())), "Transfer cancelled.");
    }

    private TransferResponse response(Transfer transfer) {
        return TransferResponse.from(transfer, queries.history(transfer.getId()));
    }
}
