package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.query.CatalogRows.VariantSnapshotRow;
import com.multivendor.marketplace.catalog.query.ProductQueryService;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/**
 * Current price and terms of variants, for checkout. The order copies them, so later catalogue changes never
 * alter a placed order (guide 4.4). Needs a service token with scope {@code catalog.read}.
 */
@Validated
@RestController
@RequestMapping("/internal/v1/variants")
@PreAuthorize("hasAuthority('SCOPE_catalog.read')")
@RequiredArgsConstructor
public class InternalCatalogController {

    private final ProductQueryService queries;

    /** Price, commission rate, return window and sellability of up to 100 variants, for checkout. Scope catalog.read. */
    @GetMapping
    public ApiResponse<List<VariantSnapshotRow>> snapshots(@RequestParam @NotEmpty @Size(max = 100) List<UUID> ids) {
        return ApiResponse.ok(queries.variantSnapshots(new LinkedHashSet<>(ids)), "Variants loaded.");
    }
}
