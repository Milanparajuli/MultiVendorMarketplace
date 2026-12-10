package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.catalog.query.CatalogRows.ProductCardRow;
import com.multivendor.marketplace.catalog.wishlist.WishlistService;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Your wishlist: products saved for later (up to 200). */
@RestController
@RequestMapping("/api/v1/catalog/wishlist")
@RequiredArgsConstructor
public class WishlistController {

    private final WishlistService wishlist;

    /** Saved products still in the shop, newest saved first, as shop cards. */
    @GetMapping
    public ApiResponse<List<ProductCardRow>> list() {
        return ApiResponse.ok(wishlist.list(), "Wishlist loaded.");
    }

    /** Just the ids, to mark saved products while browsing. */
    @GetMapping("/ids")
    public ApiResponse<List<UUID>> ids() {
        return ApiResponse.ok(wishlist.ids(), "Wishlist loaded.");
    }

    @PutMapping("/{productId}")
    public ApiResponse<Void> add(@PathVariable UUID productId) {
        wishlist.add(productId);
        return ApiResponse.ok("Saved to your wishlist.");
    }

    @DeleteMapping("/{productId}")
    public ApiResponse<Void> remove(@PathVariable UUID productId) {
        wishlist.remove(productId);
        return ApiResponse.ok("Removed from your wishlist.");
    }
}
