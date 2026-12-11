package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.imports.ProductImport;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Bulk product import from CSV (one row per variant). Needs MANAGE_PRODUCTS. */
@Validated
@RestController
@RequiredArgsConstructor
@RequiresFeature(Feature.PRODUCT_IMPORT)
public class ImportController {

    private final ProductImport imports;
    private final VendorAccess access;
    private final JdbcClient jdbc;

    /** content: the CSV text (UTF-8, up to 900 KB, about 2,000 rows). dryRun: only check. submit: send the products for review. */
    public record ImportRequest(@NotBlank @Size(max = 200) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String fileName,
                                @NotBlank @Size(max = 900_000) String content, Boolean dryRun, Boolean submit) {

        boolean isDryRun() {
            return Boolean.TRUE.equals(dryRun);
        }
    }

    public record ImportRecord(UUID id, String fileName, int rowsRead, int products, int created, int stockLines, boolean submitted,
                               Timestamp createdAt) {
    }

    /** Check (dryRun) or import a file; every problem comes back with its line, and nothing is written unless all is well. */
    @PostMapping("/api/v1/catalog/vendors/{vendorId}/imports")
    public ApiResponse<ProductImport.Result> run(@PathVariable UUID vendorId, @Valid @RequestBody ImportRequest body) {
        ProductImport.Result result = imports.run(vendorId, body.fileName().strip(), body.content(), body.isDryRun(), Boolean.TRUE.equals(body.submit()));
        String message = !result.problems().isEmpty() ? "The file has " + result.problems().size() + " problem(s)."
                : body.isDryRun() ? "The file is ready to import." : result.products() + " product(s) imported.";
        return ApiResponse.ok(result, message);
    }

    /** The CSV template with example rows. */
    @GetMapping("/api/v1/catalog/vendors/{vendorId}/imports/template")
    public ResponseEntity<byte[]> template(@PathVariable UUID vendorId) {
        access.require(vendorId, ProductService.VIEW);
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"product-import-template.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(ProductImport.template().getBytes(StandardCharsets.UTF_8));
    }

    /** The store's last 50 imports. */
    @GetMapping("/api/v1/catalog/vendors/{vendorId}/imports")
    public ApiResponse<List<ImportRecord>> history(@PathVariable UUID vendorId) {
        access.require(vendorId, ProductService.VIEW);
        return ApiResponse.ok(jdbc.sql("""
                        select id, file_name, rows_read, products, created, stock_lines, submitted, created_at from product_imports
                        where vendor_id = :v order by created_at desc limit 50""")
                .param("v", vendorId).query(ImportRecord.class).list(), "Imports loaded.");
    }
}
