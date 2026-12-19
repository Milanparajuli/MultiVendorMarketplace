package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.order.orders.OrderWorkflow.Party;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.multivendor.marketplace.shared.persistence.job.JobResult;
import com.multivendor.marketplace.shared.persistence.job.JobRun;
import com.multivendor.marketplace.shared.persistence.job.TenantJob;
import com.multivendor.marketplace.shared.kernel.tenant.TenantStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntSupplier;
import java.util.UUID;

/**
 * The two deadlines of an order (guide 6.8, 7.6), as two jobs scheduler-service runs for each marketplace: a
 * prepaid order not fully paid in time is cancelled, and a vendor part not accepted in time is cancelled. Rows
 * are claimed with SKIP LOCKED, so runs never collide; each batch is one transaction. They also run while a
 * marketplace is suspended, so held stock goes back and nobody waits on an order that cannot proceed.
 */
@Configuration(proxyBeanMethods = false)
public class OrderDeadlines {

    private static final Logger log = LoggerFactory.getLogger(OrderDeadlines.class);
    static final String PAYMENT_NOT_RECEIVED = "Payment was not received in time.";
    static final String VENDOR_DID_NOT_RESPOND = "The store did not respond in time.";
    private static final int BATCH = 50;

    private final CustomerOrderRepository orders;
    private final OrderWorkflow workflow;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public OrderDeadlines(CustomerOrderRepository orders, OrderWorkflow workflow, JdbcClient jdbc, Clock clock,
                          PlatformTransactionManager transactionManager) {
        this.orders = orders;
        this.workflow = workflow;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    private static final Set<TenantStatus> ALWAYS = EnumSet.of(TenantStatus.ACTIVE, TenantStatus.OVERDUE, TenantStatus.SUSPENDED);

    @Bean
    TenantJob paymentDeadlinesJob() {
        return job("order.payment-deadlines", "Cancels prepaid orders not fully paid by their payment deadline and releases their stock.",
                this::expireUnpaidBatch);
    }

    @Bean
    TenantJob acceptanceDeadlinesJob() {
        return job("order.acceptance-deadlines", "Cancels store parts of orders not accepted by their acceptance deadline.",
                this::expireUnacceptedBatch);
    }

    private TenantJob job(String key, String description, IntSupplier batch) {
        return new TenantJob() {
            @Override
            public String key() {
                return key;
            }

            @Override
            public String description() {
                return description;
            }

            @Override
            public Set<TenantStatus> runsWhen() {
                return ALWAYS;
            }

            @Override
            public JobResult run(JobRun run) {
                int total = 0;
                int n;
                do {
                    n = batch.getAsInt();
                    total += n;
                } while (n == BATCH && total < run.maxItems() && run.hasTime(clock));
                return JobResult.done(total, n == BATCH);
            }
        };
    }

    /** Both deadlines until nothing is due (tests). @return how many orders and vendor parts were cancelled */
    public int runOnce() {
        int total = 0;
        int n;
        while ((n = expireUnpaidBatch()) > 0) {
            total += n;
        }
        while ((n = expireUnacceptedBatch()) > 0) {
            total += n;
        }
        return total;
    }

    int expireUnpaidBatch() {
        return Objects.requireNonNull(tx.execute(status -> {
            List<UUID> ids = jdbc.sql("""
                            select id from customer_orders
                            where payment_due_at < :now and status <> 'CANCELLED' and payment_status in ('UNPAID', 'PARTIALLY_PAID')
                            order by payment_due_at limit :batch for update skip locked
                            """)
                    .param("now", Timestamp.from(clock.instant())).param("batch", BATCH).query(UUID.class).list();
            for (UUID id : ids) {
                CustomerOrder order = orders.findById(id).orElseThrow();
                List<VendorOrder> open = order.getVendorOrders().stream().filter(v -> v.getStatus().beforeDispatch()).toList();
                if (!open.isEmpty()) {
                    workflow.end(order, open, VendorOrderStatus.CANCELLED, Party.SYSTEM, PAYMENT_NOT_RECEIVED, "system");
                }
            }
            return ids.size();
        }));
    }

    int expireUnacceptedBatch() {
        return Objects.requireNonNull(tx.execute(status -> {
            List<UUID> ids = jdbc.sql("""
                            select v.id from vendor_orders v join customer_orders o on o.id = v.customer_order_id
                            where v.status = 'AWAITING_ACCEPTANCE' and v.acceptance_due_at < :now
                              -- An unpaid prepaid order cannot be accepted; the payment deadline ends it instead.
                              and (o.payment_method = 'CASH_ON_DELIVERY' or o.verified_paid - o.refunded >= o.total_payable)
                            order by v.acceptance_due_at limit :batch for update of v skip locked
                            """)
                    .param("now", Timestamp.from(clock.instant())).param("batch", BATCH).query(UUID.class).list();
            for (UUID id : ids) {
                CustomerOrder order = orders.findById(orders.findIdByVendorOrderId(id).orElseThrow()).orElseThrow();
                VendorOrder part = order.vendorOrder(id).orElseThrow();
                workflow.end(order, List.of(part), VendorOrderStatus.CANCELLED, Party.SYSTEM, VENDOR_DID_NOT_RESPOND, "system");
            }
            return ids.size();
        }));
    }
}
