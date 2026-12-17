package com.multivendor.marketplace.accounting.web;

import com.multivendor.marketplace.shared.kernel.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The look of the marketplace's invoices: logo and its own wording. Read by staff, changed by administrators. */
@RestController
@RequestMapping("/api/v1/admin/accounting/settings/invoice-template")
public class InvoiceTemplateController {

    private static final String TEXT = "^[^<>]*$";

    public record Template(
            @Size(max = 500) @Pattern(regexp = "^(https://[^\\s<>\"]+|/api/gw/files/[0-9a-f-]{36}/stores/[0-9a-f-]{36}\\.(png|jpg|webp))$") String logoUrl,
            @Size(max = 200) @Pattern(regexp = TEXT) String contactLine,
            @Size(max = 1000) @Pattern(regexp = TEXT) String terms,
            @Size(max = 300) @Pattern(regexp = TEXT) String footerNote,
            @Size(max = 80) @Pattern(regexp = TEXT) String signatureLabel) {
    }

    private final JdbcClient jdbc;

    public InvoiceTemplateController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public ApiResponse<Template> get() {
        return ApiResponse.ok(jdbc.sql("select logo_url, contact_line, terms, footer_note, signature_label from invoice_template")
                .query(Template.class).optional().orElse(new Template(null, null, null, null, null)), "Invoice template.");
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> save(@Valid @RequestBody Template t) {
        jdbc.sql("""
                        insert into invoice_template (logo_url, contact_line, terms, footer_note, signature_label)
                        values (:logo, :contact, :terms, :footer, :signature)
                        on conflict (id) do update set logo_url = :logo, contact_line = :contact, terms = :terms,
                            footer_note = :footer, signature_label = :signature""")
                .param("logo", t.logoUrl()).param("contact", t.contactLine()).param("terms", t.terms())
                .param("footer", t.footerNote()).param("signature", t.signatureLabel()).update();
        return ApiResponse.ok("Invoice template saved.");
    }
}
