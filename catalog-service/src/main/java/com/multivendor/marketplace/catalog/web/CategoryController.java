package com.multivendor.marketplace.catalog.web;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import com.multivendor.marketplace.catalog.category.CategoryService;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos.PublicCategoryResponse;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/** Public category tree, as a flat list ordered by path; {@code parentId} links the levels. */
@RestController
@RequestMapping("/api/v1/categories")
@RequiredArgsConstructor
public class CategoryController {

    private final CategoryService categories;

    /** Active categories as a flat list ordered by path; build the tree with parentId. Public, cacheable for 5 minutes. */
    @GetMapping
    @SecurityRequirements
    public ResponseEntity<ApiResponse<List<PublicCategoryResponse>>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                .body(ApiResponse.ok(categories.list(false).stream().map(PublicCategoryResponse::from).toList(), "Categories loaded."));
    }
}
