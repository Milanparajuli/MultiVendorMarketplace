package com.multivendor.marketplace.catalog;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

public enum CatalogErrorCode implements ErrorCode {

    CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "Category not found."),
    BRAND_NOT_FOUND(HttpStatus.NOT_FOUND, "Brand not found."),
    BRAND_NAME_TAKEN(HttpStatus.CONFLICT, "A brand with this name already exists."),
    CATEGORY_NAME_TAKEN(HttpStatus.CONFLICT, "A category with this name already exists at this level."),
    CATEGORY_TOO_DEEP(HttpStatus.UNPROCESSABLE_CONTENT, "Categories can be at most three levels deep."),
    CATEGORY_INACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, "This category is not open for new listings. Please choose another one."),
    PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND, "Product not found."),
    PRODUCT_NOT_EDITABLE(HttpStatus.CONFLICT, "This product can no longer be changed."),
    INVALID_PRODUCT_TRANSITION(HttpStatus.CONFLICT, "This action is not possible in the product's current status."),
    PRODUCT_INCOMPLETE(HttpStatus.UNPROCESSABLE_CONTENT, "The product is not ready for review. Please complete the highlighted items."),
    PROHIBITED_CONTENT(HttpStatus.UNPROCESSABLE_CONTENT, "The listing contains words that are not allowed on the marketplace."),
    SKU_ALREADY_USED(HttpStatus.CONFLICT, "This SKU is already used by another of your variants."),
    VARIANT_NOT_FOUND(HttpStatus.NOT_FOUND, "Variant not found."),
    LAST_ACTIVE_VARIANT(HttpStatus.UNPROCESSABLE_CONTENT, "A listed product needs at least one active variant. Hide the product instead."),
    TOO_MANY_VARIANTS(HttpStatus.UNPROCESSABLE_CONTENT, "A product can have at most 50 variants."),
    TERM_ALREADY_EXISTS(HttpStatus.CONFLICT, "This term is already on the prohibited list."),
    TERM_NOT_FOUND(HttpStatus.NOT_FOUND, "Prohibited term not found."),
    COMMISSION_OUT_OF_BOUNDS(HttpStatus.UNPROCESSABLE_CONTENT, "This commission rate is outside the range the platform allows this marketplace."),
    COMMISSION_RULE_OVERLAPS(HttpStatus.CONFLICT, "Another rule already covers this store and category for part of that period. End it first."),
    COMMISSION_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "Commission rule not found."),
    COMMISSION_RULE_ENDED(HttpStatus.CONFLICT, "This commission rule has already ended."),
    PRODUCT_HAS_NO_VARIANTS(HttpStatus.UNPROCESSABLE_CONTENT, "This product is sold as a single item without variants."),
    PRODUCT_HAS_VARIANTS(HttpStatus.UNPROCESSABLE_CONTENT, "This product has variants. Change the price on each variant."),
    REVIEW_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, "You can review a product once it has been delivered to you."),
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "Review not found."),
    WISHLIST_FULL(HttpStatus.UNPROCESSABLE_CONTENT, "Your wishlist can hold up to 200 products. Please remove one first."),
    ALREADY_IN_STOCK(HttpStatus.CONFLICT, "This item is in stock. You can order it now."),
    TOO_MANY_STOCK_ALERTS(HttpStatus.UNPROCESSABLE_CONTENT, "You are already waiting for 50 items. Please remove one first."),
    QUESTION_NOT_FOUND(HttpStatus.NOT_FOUND, "Question not found."),
    TOO_MANY_QUESTIONS(HttpStatus.TOO_MANY_REQUESTS, "You have asked several questions today. Please wait for the answers."),
    SPONSORSHIP_NOT_FOUND(HttpStatus.NOT_FOUND, "Sponsorship not found."),
    SPONSORSHIP_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "Sponsored placements are not offered on this marketplace right now."),
    SPONSORSHIP_NOT_PENDING(HttpStatus.CONFLICT, "This sponsorship has already been decided."),
    SPONSORSHIP_PRODUCT_NOT_LIVE(HttpStatus.UNPROCESSABLE_CONTENT, "Only a product that is live in the shop can be sponsored."),
    SPONSORSHIP_ALREADY_REQUESTED(HttpStatus.CONFLICT, "This product already has a sponsorship requested or running."),
    IMPORT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "The file has errors. Nothing was imported; please fix the rows listed and try again.");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    CatalogErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }
}
