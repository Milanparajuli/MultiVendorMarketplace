package com.multivendor.marketplace.catalog.web;

import com.multivendor.marketplace.shared.kernel.tenant.Feature;
import com.multivendor.marketplace.shared.kernel.tenant.RequiresFeature;
import com.multivendor.marketplace.catalog.product.ProductService;
import com.multivendor.marketplace.catalog.question.Questions;
import com.multivendor.marketplace.catalog.question.Questions.Question;
import com.multivendor.marketplace.catalog.web.dto.CatalogDtos;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.kernel.vendor.VendorAccess;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Questions and answers on products: customers ask, the store answers, staff moderate. */
@Validated
@RestController
@RequiredArgsConstructor
@RequiresFeature(Feature.PRODUCT_QUESTIONS)
public class QuestionController {

    private final Questions questions;
    private final VendorAccess access;

    public record AskRequest(@NotBlank @Size(min = 10, max = 500) @Pattern(regexp = CatalogDtos.SAFE_MULTILINE) String question,
                             @NotBlank @Size(max = 60) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String name) {
    }

    public record AnswerRequest(@NotBlank @Size(min = 2, max = 1000) @Pattern(regexp = CatalogDtos.SAFE_MULTILINE) String answer) {
    }

    public record HideRequest(@NotBlank @Size(max = 300) @Pattern(regexp = CatalogDtos.SAFE_TEXT) String reason) {
    }

    public record ProductQuestions(long total, List<Question> questions) {
    }

    /** Answered questions first, then the newest open ones. Public. */
    @GetMapping("/api/v1/products/{productId}/questions")
    @SecurityRequirements
    public ApiResponse<ProductQuestions> list(@PathVariable UUID productId, @RequestParam(defaultValue = "0") @Min(0) @Max(100) int page,
                                              @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(new ProductQuestions(questions.count(productId), questions.forProduct(productId, size, page * size)),
                "Questions loaded.");
    }

    /** Ask the store about a product; it is shown once answered (and to you straight away). */
    @PostMapping("/api/v1/products/{productId}/questions")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Question> ask(@PathVariable UUID productId, @Valid @RequestBody AskRequest body) {
        return ApiResponse.ok(questions.ask(CurrentUser.require().id(), body.name().strip(), productId, body.question().strip()),
                "Question sent to the store.");
    }

    /** Withdraw your question while it has no answer. */
    @DeleteMapping("/api/v1/products/{productId}/questions/{questionId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<Void> withdraw(@PathVariable UUID productId, @PathVariable UUID questionId) {
        questions.withdraw(CurrentUser.require().id(), questionId);
        return ApiResponse.ok("Question withdrawn.");
    }

    /** The store's questions; open=true: only unanswered ones, oldest first. Needs VIEW_REVIEWS. */
    @GetMapping("/api/v1/catalog/vendors/{vendorId}/questions")
    public ApiResponse<CursorPage<Question>> forVendor(@PathVariable UUID vendorId, @RequestParam(defaultValue = "true") boolean open,
                                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        access.require(vendorId, ProductService.VIEW_REVIEWS);
        return ApiResponse.ok(questions.forVendor(vendorId, open, page, size), "Questions loaded.");
    }

    /** Answer publicly (or correct the answer). Needs REPLY_REVIEWS. */
    @PutMapping("/api/v1/catalog/vendors/{vendorId}/questions/{questionId}/answer")
    public ApiResponse<Question> answer(@PathVariable UUID vendorId, @PathVariable UUID questionId, @Valid @RequestBody AnswerRequest body) {
        UUID actor = access.require(vendorId, ProductService.REPLY_REVIEWS);
        return ApiResponse.ok(questions.answer(vendorId, questionId, body.answer().strip(), actor.toString()), "Answer posted.");
    }

    /** Every question, newest first; hidden filters to hidden (true) or visible (false) ones. */
    @GetMapping("/api/v1/admin/catalog/questions")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<CursorPage<Question>> all(@RequestParam(required = false) Boolean hidden,
                                                 @RequestParam(defaultValue = "0") @Min(0) int page,
                                                 @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ApiResponse.ok(questions.all(hidden, page, size), "Questions loaded.");
    }

    @PutMapping("/api/v1/admin/catalog/questions/{questionId}/hidden")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<Question> hide(@PathVariable UUID questionId, @Valid @RequestBody HideRequest body) {
        return ApiResponse.ok(questions.moderate(questionId, body.reason().strip()), "Question hidden.");
    }

    @DeleteMapping("/api/v1/admin/catalog/questions/{questionId}/hidden")
    @PreAuthorize("hasAnyRole('MODERATOR', 'ADMIN')")
    public ApiResponse<Question> show(@PathVariable UUID questionId) {
        return ApiResponse.ok(questions.moderate(questionId, null), "Question shown again.");
    }
}
