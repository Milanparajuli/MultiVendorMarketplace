package com.multivendor.marketplace.payment.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Payment settings ({@code mvm.payment.*}); see application.yaml for what each one means.
 */
@Validated
@ConfigurationProperties("mvm.payment")
public record PaymentProperties(
        @NotBlank String orderUrl,
        @NotBlank String masterKey,
        @NotBlank String masterKeyId,
        @NotEmpty List<String> returnOrigins,
        boolean allowTestCredentials,
        @NotNull Duration esewaAttemptTtl,
        @NotNull Duration khaltiAttemptTtl,
        @NotNull Duration watchAfterExpiry,
        @NotNull Duration reviewAfter,
        @NotNull Duration giveUpAfter,
        @Min(1) int breakerFailures,
        @NotNull Duration breakerOpenFor,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout,
        @Valid @NotNull Esewa esewa,
        @Valid @NotNull Khalti khalti) {

    public record Esewa(@Valid @NotNull EsewaUrls test, @Valid @NotNull EsewaUrls live) {
    }

    public record EsewaUrls(@NotBlank String formUrl, @NotBlank String statusUrl) {
    }

    public record Khalti(@Valid @NotNull KhaltiUrls test, @Valid @NotNull KhaltiUrls live) {
    }

    public record KhaltiUrls(@NotBlank String baseUrl) {
    }

    public PaymentProperties {
        returnOrigins = returnOrigins == null ? List.of() : returnOrigins.stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
