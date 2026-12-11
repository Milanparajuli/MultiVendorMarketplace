package com.multivendor.marketplace.catalog.question;

import com.multivendor.marketplace.catalog.CatalogErrorCode;
import com.multivendor.marketplace.catalog.event.CatalogEvents;
import com.multivendor.marketplace.catalog.moderation.ContentScreen;
import com.multivendor.marketplace.shared.kernel.api.CursorPage;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Questions about a product. A signed-in customer asks (screened like listings; at most {@link #DAILY_LIMIT} a day);
 * the store sees open questions and answers publicly; the asker is told. Staff may hide a question with a reason.
 * The public list shows answered questions first, then the newest unanswered ones.
 */
@Component
public class Questions {

    static final int DAILY_LIMIT = 10;

    private final JdbcClient jdbc;
    private final ContentScreen screen;
    private final CatalogEvents events;
    private final AuditTrail audit;
    private final Clock clock;

    public Questions(JdbcClient jdbc, ContentScreen screen, CatalogEvents events, AuditTrail audit, Clock clock) {
        this.jdbc = jdbc;
        this.screen = screen;
        this.events = events;
        this.audit = audit;
        this.clock = clock;
    }

    /** customerId is null in public views. */
    public record Question(UUID id, UUID productId, String productSlug, String productTitle, UUID customerId, String askerName,
                           String question, String answer, Instant answeredAt, boolean hidden, String hiddenReason, Instant createdAt) {
        public Question forPublic() {
            return new Question(id, productId, productSlug, productTitle, null, askerName, question, answer, answeredAt, false, null, createdAt);
        }
    }

    private static final String COLUMNS = """
            q.id, q.product_id, p.slug as product_slug, p.title as product_title, q.customer_id, q.asker_name, q.question,
            q.answer, q.answered_at, q.hidden, q.hidden_reason, q.created_at""";

    @Transactional(readOnly = true)
    public List<Question> forProduct(UUID productId, int limit, int offset) {
        return jdbc.sql("select " + COLUMNS + " from product_questions q join products p on p.id = q.product_id"
                        + " where q.product_id = :p and not q.hidden and q.deleted_at is null"
                        + " order by (q.answer is null), coalesce(q.answered_at, q.created_at) desc, q.id limit :n offset :o")
                .param("p", productId).param("n", limit).param("o", offset).query(Question.class).list()
                .stream().map(Question::forPublic).toList();
    }

    @Transactional(readOnly = true)
    public long count(UUID productId) {
        return jdbc.sql("select count(*) from product_questions where product_id = :p and not hidden and deleted_at is null").param("p", productId)
                .query(Long.class).single();
    }

    @Transactional
    public Question ask(UUID customerId, String askerName, UUID productId, String text) {
        screen.check(Map.of("question", text));
        Instant now = clock.instant();
        long today = jdbc.sql("select count(*) from product_questions where customer_id = :c and created_at > :since")
                .param("c", customerId).param("since", Timestamp.from(now.minus(1, ChronoUnit.DAYS))).query(Long.class).single();
        if (today >= DAILY_LIMIT) {
            throw new BusinessException(CatalogErrorCode.TOO_MANY_QUESTIONS);
        }
        var product = jdbc.sql("""
                        select p.id, p.vendor_id, p.slug, p.title from products p join vendor_states vs on vs.vendor_id = p.vendor_id
                        where p.id = :p and p.status = 'ACTIVE' and vs.status = 'ACTIVE'""")
                .param("p", productId).query(ProductRef.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.PRODUCT_NOT_FOUND));
        UUID id = UuidV7.generate();
        jdbc.sql("""
                        insert into product_questions (id, product_id, vendor_id, customer_id, asker_name, question, created_at)
                        values (:id, :p, :v, :c, :name, :q, :now)""")
                .param("id", id).param("p", productId).param("v", product.vendorId()).param("c", customerId)
                .param("name", askerName).param("q", text).param("now", Timestamp.from(now)).update();
        events.questionAsked(new CatalogEvents.QuestionAsked(id, productId, product.vendorId(), product.slug(), product.title(), text));
        return one(id);
    }

    /** The asker may delete a question nobody has answered yet. */
    @Transactional
    public void withdraw(UUID customerId, UUID questionId) {
        // Soft delete: hidden everywhere, kept for the record.
        int removed = jdbc.sql("""
                        update product_questions set deleted_at = :now
                        where id = :id and customer_id = :c and answer is null and deleted_at is null""")
                .param("id", questionId).param("c", customerId).param("now", Timestamp.from(clock.instant())).update();
        if (removed == 0) {
            throw new BusinessException(CatalogErrorCode.QUESTION_NOT_FOUND);
        }
    }

    /** A store's questions; open: only those still waiting for an answer (oldest first), otherwise newest first. */
    @Transactional(readOnly = true)
    public CursorPage<Question> forVendor(UUID vendorId, boolean open, int page, int size) {
        List<Question> rows = jdbc.sql("select " + COLUMNS + " from product_questions q join products p on p.id = q.product_id"
                        + " where q.vendor_id = :v and q.deleted_at is null" + (open ? " and q.answer is null and not q.hidden order by q.created_at, q.id"
                        : " order by q.created_at desc, q.id desc") + " limit :n offset :o")
                .param("v", vendorId).param("n", size + 1).param("o", page * size).query(Question.class).list();
        boolean more = rows.size() > size;
        List<Question> content = more ? rows.subList(0, size) : rows;
        return new CursorPage<>(content.stream().map(q -> new Question(q.id(), q.productId(), q.productSlug(), q.productTitle(), null,
                q.askerName(), q.question(), q.answer(), q.answeredAt(), q.hidden(), q.hiddenReason(), q.createdAt())).toList(),
                more ? String.valueOf(page + 1) : null, more);
    }

    /** The store answers (or corrects its answer); the asker is told the first time. */
    @Transactional
    public Question answer(UUID vendorId, UUID questionId, String text, String actor) {
        screen.check(Map.of("answer", text));
        Question before = one(questionId);
        int updated = jdbc.sql("""
                        update product_questions set answer = :a, answered_by = :by, answered_at = :now
                        where id = :id and vendor_id = :v and not hidden and deleted_at is null""")
                .param("a", text).param("by", actor).param("now", Timestamp.from(clock.instant()))
                .param("id", questionId).param("v", vendorId).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.QUESTION_NOT_FOUND);
        }
        if (before.answer() == null) {
            events.questionAnswered(new CatalogEvents.QuestionAnswered(questionId, before.productId(), before.customerId(),
                    before.productSlug(), before.productTitle()));
        }
        audit.record("QUESTION_ANSWERED", "PRODUCT_QUESTION", questionId, Map.of("vendorId", vendorId));
        return one(questionId);
    }

    /** Every question, newest first, for moderation; hidden: only hidden ones (true) or only visible ones (false). */
    @Transactional(readOnly = true)
    public CursorPage<Question> all(Boolean hidden, int page, int size) {
        List<Question> rows = jdbc.sql("select " + COLUMNS + " from product_questions q join products p on p.id = q.product_id"
                        + " where q.deleted_at is null" + (hidden == null ? "" : " and q.hidden = :h") + " order by q.created_at desc, q.id desc limit :n offset :o")
                .param("h", hidden == null ? Boolean.FALSE : hidden).param("n", size + 1).param("o", page * size)
                .query(Question.class).list();
        boolean more = rows.size() > size;
        return new CursorPage<>(more ? rows.subList(0, size) : rows, more ? String.valueOf(page + 1) : null, more);
    }

    /** Staff hide a question (with its answer) giving a reason, or show it again with null. */
    @Transactional
    public Question moderate(UUID questionId, String hideReason) {
        int updated = jdbc.sql("update product_questions set hidden = :h, hidden_reason = :r where id = :id and deleted_at is null")
                .param("h", hideReason != null).param("r", hideReason).param("id", questionId).update();
        if (updated == 0) {
            throw new BusinessException(CatalogErrorCode.QUESTION_NOT_FOUND);
        }
        audit.record(hideReason == null ? "QUESTION_SHOWN" : "QUESTION_HIDDEN", "PRODUCT_QUESTION", questionId,
                Map.of("reason", hideReason == null ? "" : hideReason));
        return one(questionId);
    }

    private Question one(UUID id) {
        return jdbc.sql("select " + COLUMNS + " from product_questions q join products p on p.id = q.product_id where q.id = :id")
                .param("id", id).query(Question.class).optional()
                .orElseThrow(() -> new BusinessException(CatalogErrorCode.QUESTION_NOT_FOUND));
    }

    record ProductRef(UUID id, UUID vendorId, String slug, String title) {
    }
}
