package com.multivendor.marketplace.communication.web;

import com.multivendor.marketplace.communication.mail.MailOutbox;
import com.multivendor.marketplace.communication.channel.EmailLayout;
import com.multivendor.marketplace.communication.config.Marketplaces;
import com.multivendor.marketplace.communication.mail.EmailTemplates;
import com.multivendor.marketplace.communication.mail.MailSettings;
import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The marketplace's mail server, email wording and own template variables. Administrators. */
@Validated
@RestController
@RequestMapping("/api/v1/admin/email")
@PreAuthorize("hasRole('ADMIN')")
public class EmailAdminController {

    private final MailSettings settings;
    private final EmailTemplates templates;
    private final MailOutbox outbox;
    private final Clock clock;
    private final Marketplaces marketplaces;

    public EmailAdminController(MailSettings settings, EmailTemplates templates, MailOutbox outbox, Marketplaces marketplaces, Clock clock) {
        this.clock = clock;
        this.settings = settings;
        this.templates = templates;
        this.outbox = outbox;
        this.marketplaces = marketplaces;
    }

    public record SettingsRequest(boolean enabled, @NotBlank @Size(max = 253) @Pattern(regexp = "^[A-Za-z0-9.-]+$") String host, int port,
                                  @NotNull @Pattern(regexp = "^(STARTTLS|SSL)$") String security, @NotBlank @Size(max = 254) String username,
                                  @Size(max = 200) String password, @NotBlank @Email @Size(max = 254) String fromAddress,
                                  @Size(max = 80) @Pattern(regexp = "^[^<>\\r\\n]*$") String fromName) {
        @Override
        public String toString() {
            return "SettingsRequest[host=" + host + ", password=***]";
        }
    }

    public record TestRequest(@NotBlank @Email @Size(max = 254) String to) {
    }

    public record TemplateRequest(@NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 4000) String body,
                                  @NotBlank @Size(max = 500) String footer) {
    }

    public record Variable(@NotBlank @Pattern(regexp = "^[a-z][A-Za-z0-9]{0,39}$") String name, @NotBlank @Size(max = 500) String value) {
    }

    public record VariablesRequest(@NotNull @Size(max = 30) List<@Valid Variable> variables) {
    }

    /** data is null when the marketplace has no mail server of its own yet. The password is never returned. */
    @GetMapping("/settings")
    public ApiResponse<MailSettings.View> settings() {
        return ApiResponse.ok(settings.view().orElse(null), "Mail settings.");
    }

    @PutMapping("/settings")
    public ApiResponse<Void> save(@Valid @RequestBody SettingsRequest b) {
        settings.save(new MailSettings.Change(b.enabled(), b.host(), b.port(), b.security(), b.username(), b.password(),
                b.fromAddress(), b.fromName()));
        return ApiResponse.ok("Mail settings saved.");
    }

    /** Queues a test message through the saved settings; the result shows in GET /settings (lastSentAt, lastError). */
    @PostMapping("/settings/test")
    public ApiResponse<Void> test(@Valid @RequestBody TestRequest b) {
        String marketplace = marketplaces.name();
        outbox.add(EmailLayout.build(b.to(), null, marketplace, "Test email from " + marketplace,
                List.of("Your mail settings work."), null, null, null, "Sent from the email settings page."),
                clock.instant().plus(Duration.ofMinutes(5)));
        return ApiResponse.ok("Test email queued.");
    }

    @GetMapping("/templates")
    public ApiResponse<List<EmailTemplates.Template>> templates() {
        return ApiResponse.ok(templates.all(), "Email templates.");
    }

    @PutMapping("/templates/{key}")
    public ApiResponse<Void> saveTemplate(@PathVariable String key, @Valid @RequestBody TemplateRequest b) {
        templates.save(key, b.subject(), b.body(), b.footer());
        return ApiResponse.ok("Template saved.");
    }

    @DeleteMapping("/templates/{key}")
    public ApiResponse<Void> resetTemplate(@PathVariable String key) {
        templates.reset(key);
        return ApiResponse.ok("Template reset to the default wording.");
    }

    @GetMapping("/variables")
    public ApiResponse<List<Variable>> variables() {
        return ApiResponse.ok(templates.variables().entrySet().stream().map(e -> new Variable(e.getKey(), e.getValue())).toList(),
                "Your variables.");
    }

    @PutMapping("/variables")
    public ApiResponse<Void> saveVariables(@Valid @RequestBody VariablesRequest b) {
        Map<String, String> values = new LinkedHashMap<>();
        b.variables().forEach(v -> values.put(v.name(), v.value()));
        templates.saveVariables(values);
        return ApiResponse.ok("Variables saved.");
    }
}
