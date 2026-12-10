package com.multivendor.marketplace.catalog.moderation;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.product.Product;
import com.multivendor.marketplace.shared.kernel.api.ApiFieldError;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Screens listing text against the prohibited list (guide 4.5). Whole words or phrases match, case- and
 * accent-insensitively, so "gun" blocks "Gun oil" but not "Gunny bag". The moderator still reviews every
 * submission; this only stops the obvious cases before they reach the queue.
 */
@Service
@RequiredArgsConstructor
public class ContentScreen {

    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private final ProhibitedTermRepository terms;
    private final AuditTrail audit;

    @Transactional(readOnly = true)
    public void check(Product product) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("title", product.getTitle());
        fields.put("description", product.getDescription());
        for (int i = 0; i < product.getSpecifications().size(); i++) {
            var spec = product.getSpecifications().get(i);
            fields.put("specifications[" + i + "]", spec.getName() + " " + spec.getValue());
        }
        check(fields);
    }

    /** Screens any customer-facing text (e.g. a review); field name to text, null texts skipped. */
    @Transactional(readOnly = true)
    public void check(Map<String, String> fields) {
        List<Pattern> patterns = terms.findAll().stream()
                .map(t -> Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(normalize(t.getTerm())) + "(?![\\p{L}\\p{N}])"))
                .toList();
        if (patterns.isEmpty()) {
            return;
        }
        List<ApiFieldError> errors = new ArrayList<>();
        fields.forEach((field, text) -> {
            if (text == null) {
                return;
            }
            String normalized = normalize(text);
            if (patterns.stream().anyMatch(p -> p.matcher(normalized).find())) {
                errors.add(new ApiFieldError(field, "PROHIBITED_TERM", "contains a term that is not allowed"));
            }
        });
        if (!errors.isEmpty()) {
            throw new BusinessException(CatalogErrorCode.PROHIBITED_CONTENT, CatalogErrorCode.PROHIBITED_CONTENT.defaultMessage(), errors);
        }
    }

    @Transactional
    public ProhibitedTerm add(String term, UUID actor) {
        String clean = term.strip().replaceAll("\\s+", " ");
        if (terms.existsByTermIgnoreCase(clean)) {
            throw new BusinessException(CatalogErrorCode.TERM_ALREADY_EXISTS);
        }
        ProhibitedTerm saved = terms.save(new ProhibitedTerm(clean, actor));
        audit.record("PROHIBITED_TERM_ADDED", "PROHIBITED_TERM", saved.getId(), Map.of("term", clean));
        return saved;
    }

    @Transactional
    public void remove(UUID id) {
        ProhibitedTerm term = terms.findById(id).orElseThrow(() -> new BusinessException(CatalogErrorCode.TERM_NOT_FOUND));
        terms.delete(term);
        audit.record("PROHIBITED_TERM_REMOVED", "PROHIBITED_TERM", id, Map.of("term", term.getTerm()));
    }

    @Transactional(readOnly = true)
    public List<ProhibitedTerm> list() {
        return terms.findAllByOrderByTermAsc();
    }

    static String normalize(String text) {
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
