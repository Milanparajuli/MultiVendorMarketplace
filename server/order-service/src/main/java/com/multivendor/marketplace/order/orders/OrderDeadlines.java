package com.multivendor.marketplace.order.orders;

import com.multivendor.marketplace.order.orders.OrderWorkflow.Party;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The two deadlines of an order (guide 6.8, 7.6): a prepaid order not fully paid in time is cancelled, and a
 * vendor part not accepted in time is cancelled. Rows are claimed with SKIP LOCKED, so several instances can run
 * this at once; each batch is one transaction.
 */
@Component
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

    @Scheduled(fixedDelayString = "${mvm.order.deadline-check-interval:PT1M}", initialDelayString = "${mvm.order.deadline-initial-delay:PT30S}")
    public void run() {
        tenantSchemas.forEachTenant(tenant -> runOnce());
    }

    @org.springframework.beans.factory.annotation.Autowired
    private com.multivendor.marketplace.common.data.tenant.TenantSchemas tenantSchemas;

    /** @return how many orders and vendor parts were cancelled */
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
                            select id from vendor_orders where status = 'AWAITING_ACCEPTANCE' and acceptance_due_at < :now
                            order by acceptance_due_at limit :batch for update skip locked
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
