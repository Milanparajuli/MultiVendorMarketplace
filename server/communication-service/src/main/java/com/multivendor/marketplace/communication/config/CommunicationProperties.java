package com.multivendor.marketplace.communication.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param authUrl   auth-service: a user's email address and name
 * @param vendorUrl vendor-service: which store members to tell
 * @param deviceUrl device-service: a user's push tokens
 * @param appUrl    the marketplace's web address for links in emails; {@code {slug}} becomes the marketplace's slug,
 *                  e.g. {@code https://{slug}.example.com} or {@code http://{slug}.localhost:3000}
 * @param codeSecret key for hashing one-time codes (at least 32 characters); a database copy alone cannot test codes
 * @param platformName how emails to platform accounts (the super-admin) are signed
 */
@Validated
@ConfigurationProperties("mvm.communication")
public record CommunicationProperties(@NotBlank String authUrl, @NotBlank String vendorUrl, @NotBlank String deviceUrl,
                                      @NotBlank @Pattern(regexp = "^https?://\\S+$") String appUrl,
                                      @NotBlank @Size(min = 32) String codeSecret, @NotBlank String platformName,
                                      @NotNull @Valid Mail mail, @NotNull @Valid Push push, @NotNull @Valid Dispatch dispatch) {

    /** @param from the sender address; the display name is the marketplace's name */
    public record Mail(@NotBlank @Email String from) {
    }

    /**
     * @param credentialsFile path to the Firebase service account JSON; empty turns push notifications off (in-app and
     *                        email still work)
     * @param endpoint        FCM's base URL (replaced in tests)
     */
    public record Push(String credentialsFile, @NotBlank String endpoint) {

        public boolean enabled() {
            return credentialsFile != null && !credentialsFile.isBlank();
        }
    }

    /** @param every how often due work is looked for; @param batch items claimed per look */
    public record Dispatch(@NotNull Duration every, @NotNull Duration initialDelay, int batch) {
    }
}
