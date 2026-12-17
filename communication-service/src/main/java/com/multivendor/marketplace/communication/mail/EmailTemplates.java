package com.multivendor.marketplace.communication.mail;

import com.multivendor.marketplace.communication.CommunicationErrorCode;
import com.multivendor.marketplace.communication.notify.NotificationKind;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The wording of every email: a built-in default per template, which a marketplace's administrators may replace.
 * {@code {{variable}}} is filled in once, so a value can never expand into another variable; the layout escapes all of
 * it. Codes and buttons are added by the layout, so no edit can remove them. A notification kind without wording of its
 * own uses the {@code NOTIFICATION} template.
 */
@Component
public class EmailTemplates {

    public static final String NOTIFICATION = "NOTIFICATION";
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*([A-Za-z0-9]+)\\s*}}");

    /** @param variables what this template can use, besides the administrators' own variables */
    public record Template(String key, String subject, String body, String footer, List<String> variables, boolean customised) {
    }

    /** A template with its variables filled in. */
    public record Wording(String subject, List<String> paragraphs, String footer) {
    }

    private static final Map<String, Template> DEFAULTS = defaults();

    private final JdbcClient jdbc;
    private final AuditTrail audit;
    private final Clock clock;

    EmailTemplates(JdbcClient jdbc, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<Template> all() {
        Map<String, Template> saved = new HashMap<>();
        jdbc.sql("select template_key, subject, body, footer from email_templates")
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}).list()
                .forEach(r -> {
                    Template base = DEFAULTS.get(r[0]);
                    if (base != null) {
                        saved.put(r[0], new Template(r[0], r[1], r[2], r[3], base.variables(), true));
                    }
                });
        return DEFAULTS.values().stream().map(t -> saved.getOrDefault(t.key(), t)).toList();
    }

    @Transactional
    private static void requireKnown(String field, String text, Set<String> allowed) {
        List<String> unknown = VARIABLE.matcher(text).results().map(m -> m.group(1)).filter(v -> !allowed.contains(v)).toList();
        if (!unknown.isEmpty()) {
            throw BusinessException.invalidField(field, "UnknownVariable", "unknown variable: " + String.join(", ", unknown));
        }
    }

    public void save(String key, String subject, String body, String footer) {
        Template base = known(key);
        Set<String> allowed = new LinkedHashSet<>(base.variables());
        allowed.addAll(variables().keySet());
        requireKnown("subject", subject, allowed);
        requireKnown("body", body, allowed);
        requireKnown("footer", footer, allowed);
        jdbc.sql("""
                        insert into email_templates (template_key, subject, body, footer, updated_at)
                        values (:key, :subject, :body, :footer, :now)
                        on conflict (template_key) do update set subject = excluded.subject, body = excluded.body,
                            footer = excluded.footer, updated_at = excluded.updated_at""")
                .param("key", key).param("subject", subject.strip()).param("body", body.strip()).param("footer", footer.strip())
                .param("now", Timestamp.from(clock.instant())).update();
        audit.record("EMAIL_TEMPLATE_CHANGED", "EMAIL_TEMPLATE", TenantContext.requireTenantId(), Map.of("template", key));
    }

    /** Back to the built-in wording. */
    @Transactional
    public void reset(String key) {
        known(key);
        jdbc.sql("delete from email_templates where template_key = :key").param("key", key).update();
        audit.record("EMAIL_TEMPLATE_RESET", "EMAIL_TEMPLATE", TenantContext.requireTenantId(), Map.of("template", key));
    }

    @Transactional(readOnly = true)
    public Map<String, String> variables() {
        Map<String, String> own = new LinkedHashMap<>();
        jdbc.sql("select name, value from template_variables order by name")
                .query((rs, n) -> own.put(rs.getString(1), rs.getString(2))).list();
        return own;
    }

    /** Replaces the administrators' variables. */
    @Transactional
    public void saveVariables(Map<String, String> values) {
        jdbc.sql("delete from template_variables").update();
        values.forEach((name, value) -> jdbc.sql("insert into template_variables (name, value) values (:n, :v)")
                .param("n", name).param("v", value).update());
        audit.record("EMAIL_VARIABLES_CHANGED", "EMAIL_TEMPLATE", TenantContext.requireTenantId(), Map.of("count", values.size()));
    }

    /**
     * @param key      a template key; a notification kind falls back to {@code NOTIFICATION}
     * @param values   this email's own variables; they win over the administrators' variables of the same name
     */
    public Wording render(String key, Map<String, String> values) {
        boolean tenant = TenantContext.current() != null && !TenantContext.isPlatform();
        Template template = (tenant ? saved(key) : Optional.<Template>empty())
                .or(() -> tenant && isNotification(key) ? saved(NOTIFICATION) : Optional.empty())
                .orElseGet(() -> DEFAULTS.get(isNotification(key) ? NOTIFICATION : key));
        Map<String, String> all = new HashMap<>(tenant ? variables() : Map.of());
        all.putAll(values);
        List<String> paragraphs = Pattern.compile("\\R\\s*\\R").splitAsStream(fill(template.body(), all))
                .map(String::strip).filter(p -> !p.isEmpty()).toList();
        return new Wording(fill(template.subject(), all).replaceAll("\\R", " "), paragraphs, fill(template.footer(), all));
    }

    private Optional<Template> saved(String key) {
        return jdbc.sql("select subject, body, footer from email_templates where template_key = :key").param("key", key)
                .query((rs, n) -> new Template(key, rs.getString(1), rs.getString(2), rs.getString(3), List.of(), true)).optional();
    }

    private static String fill(String text, Map<String, String> values) {
        return VARIABLE.matcher(text).replaceAll(m -> Matcher.quoteReplacement(values.getOrDefault(m.group(1), "")));
    }

    private static boolean isNotification(String key) {
        return Arrays.stream(NotificationKind.values()).anyMatch(k -> k.emailed() && k.name().equals(key));
    }

    private static Template known(String key) {
        Template template = DEFAULTS.get(key);
        if (template == null) {
            throw new BusinessException(CommunicationErrorCode.EMAIL_TEMPLATE_NOT_FOUND);
        }
        return template;
    }

    private static Map<String, Template> defaults() {
        Map<String, Template> map = new LinkedHashMap<>();
        List<String> code = List.of("name", "marketplace", "minutes");
        add(map, "EMAIL_VERIFICATION", "Your verification code for {{marketplace}}", "Use this code to confirm your email address:",
                "The code expires in {{minutes}} minutes. If you did not create an account, you can ignore this email.", code);
        add(map, "PASSWORD_RESET", "Reset your {{marketplace}} password", "Use this code to reset your password:",
                "The code expires in {{minutes}} minutes. If you did not ask to reset your password, ignore this email: your password stays the same.",
                code);
        add(map, "SIGN_IN", "Your sign-in code for {{marketplace}}", "Use this code to finish signing in:",
                "The code expires in {{minutes}} minutes. If you are not signing in, change your password now.", code);
        add(map, "STORE_INVITATION", "{{storeName}} invited you to join their team on {{marketplace}}",
                "{{storeName}} would like you to help run their store on {{marketplace}}.\n\n"
                        + "Open the link, then sign in or create an account with this email address to accept.",
                "The invitation expires on {{expiresOn}}. If you were not expecting it, you can ignore this email.",
                List.of("marketplace", "storeName", "expiresOn"));
        List<String> notification = List.of("name", "marketplace", "title", "message");
        String footer = "You received this email because you have an account at {{marketplace}}.";
        add(map, NOTIFICATION, "{{title}}", "{{message}}", footer, notification);
        Arrays.stream(NotificationKind.values()).filter(NotificationKind::emailed)
                .forEach(k -> add(map, k.name(), "{{title}}", "{{message}}", footer, notification));
        return map;
    }

    private static void add(Map<String, Template> map, String key, String subject, String body, String footer, List<String> variables) {
        map.put(key, new Template(key, subject, body, footer, variables, false));
    }
}
