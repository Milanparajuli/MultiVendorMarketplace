package com.multivendor.marketplace.vendor.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.vendor.VendorErrorCode;
import com.multivendor.marketplace.vendor.domain.VendorRepository;
import com.multivendor.marketplace.vendor.domain.VendorStatus;
import com.multivendor.marketplace.vendor.query.VendorQueryService;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.StoreCardResponse;
import com.multivendor.marketplace.vendor.web.dto.VendorDtos.StoreResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** Public store directory. Only active vendors are visible. */
@RestController
@RequestMapping("/api/v1/stores")
@RequiredArgsConstructor
public class StoreController {

    private final VendorQueryService queries;
    private final VendorRepository vendors;

    /** Public store directory: active vendors, newest first, cursor-paginated. Public, cacheable. */
    @GetMapping
    @SecurityRequirements
    public ResponseEntity<ApiResponse<CursorPage<StoreCardResponse>>> list(
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(required = false) @Size(max = 200) String cursor,
            @RequestParam(defaultValue = "24") @Min(1) @Max(60) int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(30)).cachePublic())
                .body(ApiResponse.ok(queries.listStores(q, cursor, size, StoreCardResponse::from), "Stores loaded."));
    }

    /** A public store page by slug. Public, cacheable. */
    @GetMapping("/{slug}")
    @SecurityRequirements
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<StoreResponse>> get(@PathVariable @Pattern(regexp = "^[a-z0-9-]{1,80}$") String slug) {
        var vendor = vendors.findBySlugAndStatus(slug, VendorStatus.ACTIVE)
                .orElseThrow(() -> new BusinessException(VendorErrorCode.VENDOR_NOT_FOUND));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(60)).cachePublic())
                .body(ApiResponse.ok(StoreResponse.from(vendor), "Store loaded."));
    }
}
