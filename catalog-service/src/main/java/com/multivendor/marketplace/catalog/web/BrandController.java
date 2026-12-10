package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.brand.Brands;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Brands: a public list for the shop window, and the admin's list to keep. */
@Validated
@RestController
public class BrandController {

    private final Brands brands;

    public BrandController(Brands brands) {
        this.brands = brands;
    }

    public record BrandRequest(@NotBlank @Size(min = 2, max = 80) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String name,
                               @Size(max = 500) @Pattern(regexp = CatalogDtos.HTTPS_URL) String logoUrl,
                               Boolean featured) {
    }

    public record BrandUpdateRequest(@NotBlank @Size(min = 2, max = 80) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String name,
                                     @Size(max = 500) @Pattern(regexp = CatalogDtos.HTTPS_URL) String logoUrl,
                                     Boolean featured, @NotNull Boolean active, @NotNull Long version) {
    }

    /** Active brands, featured first, with how many products each has on sale. Public, cacheable for 5 minutes. */
    @GetMapping("/api/v1/catalog/brands")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<List<Brands.Brand>>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(ApiResponse.ok(brands.list(false), "Brands loaded."));
    }

    /** One active brand by its slug. Public. */
    @GetMapping("/api/v1/catalog/brands/{slug}")
    @SecurityRequirements
    public ApiResponse<Brands.Brand> get(@PathVariable @Pattern(regexp = "^[a-z0-9-]{1,100}$") String slug) {
        return ApiResponse.ok(brands.bySlug(slug), "Brand loaded.");
    }

    /** Every brand, hidden ones too. MODERATOR or ADMIN. */
    @GetMapping("/api/v1/admin/catalog/brands")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<List<Brands.Brand>> all() {
        return ApiResponse.ok(brands.list(true), "Brands loaded.");
    }

    /** Add a brand. ADMIN. */
    @PostMapping("/api/v1/admin/catalog/brands")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Brands.Brand> create(@Valid @RequestBody BrandRequest body) {
        return ApiResponse.ok(brands.create(body.name().strip(), blank(body.logoUrl()), Boolean.TRUE.equals(body.featured())), "Brand added.");
    }

    /** Rename, change the logo, feature, or hide a brand (hidden brands keep their products but are not offered). ADMIN. */
    @PutMapping("/api/v1/admin/catalog/brands/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Brands.Brand> update(@PathVariable UUID id, @Valid @RequestBody BrandUpdateRequest body) {
        return ApiResponse.ok(brands.update(id, body.name().strip(), blank(body.logoUrl()), Boolean.TRUE.equals(body.featured()), body.active(),
                body.version()), "Brand saved.");
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
