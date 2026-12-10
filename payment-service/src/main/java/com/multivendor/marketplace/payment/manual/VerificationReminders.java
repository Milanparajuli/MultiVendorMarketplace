package com.multivendor.marketplace.payment.manual;

import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import com.multivendor.marketplace.shared.persistence.event.OutboxPublisher;
import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * payment.verification-reminders: tells finance staff (through communication-service) about each bank transfer, QR
 * or cash payment still unchecked a day after it was recorded (guide 15.4). Once per payment.
 */
@Component
public class VerificationReminders implements TenantJob {

    public static final String OVERDUE = "payment.verification-overdue";
    static final Duration AFTER = Duration.ofHours(24);

    private final JdbcClient jdbc;
    private final OutboxPublisher outbox;
    private final Clock clock;
    private final TransactionTemplate tx;

    public VerificationReminders(JdbcClient jdbc, OutboxPublisher outbox, Clock clock, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public record Overdue(UUID paymentId, UUID orderId, String orderNumber, String method, BigDecimal amount) {
    }

    @Override
    public String key() {
        return "payment.verification-reminders";
    }

    @Override
    public String description() {
        return "Tells finance staff about payments waiting more than a day to be checked.";
    }

    @Override
    public Set<TenantStatus> runsWhen() {
        return EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE);
    }

    @Override
    public JobResult run(JobRun run) {
        int limit = Math.min(run.maxItems(), 500);
        Integer done = tx.execute(s -> {
            Timestamp now = Timestamp.from(clock.instant());
            List<Overdue> due = jdbc.sql("""
                            select id as payment_id, order_id, order_number, method, claimed_amount as amount from manual_payments
                            where status = 'SUBMITTED' and overdue_notified_at is null and created_at < :before
                            order by created_at limit :limit for update skip locked""")
                    .param("before", Timestamp.from(clock.instant().minus(AFTER))).param("limit", limit).query(Overdue.class).list();
            for (Overdue o : due) {
                jdbc.sql("update manual_payments set overdue_notified_at = :now where id = :id").param("now", now).param("id", o.paymentId()).update();
                outbox.publish(OVERDUE, o.paymentId(), o);
            }
            return due.size();
        });
        return JobResult.done(done == null ? 0 : done, done != null && done == limit);
    }
}
