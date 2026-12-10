package com.multivendor.marketplace.accounting.tax;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.ledger.CashRules;
import com.multivendor.marketplace.accounting.ledger.Journal;
import com.multivendor.marketplace.accounting.ledger.Journal.Entry;
import com.multivendor.marketplace.accounting.ledger.Journal.Kind;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.shared.kernel.security.CurrentUser;
import com.multivendor.marketplace.shared.persistence.AuditTrail;
import com.multivendor.marketplace.shared.persistence.UuidV7;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.multivendor.marketplace.accounting.ledger.Accounts.*;

/**
 * Suppliers' bills (the Purchase Book) and paying them, with input VAT and TDS (guide 13.3 event 7). A bill is
 * booked when it arrives, not when it is paid; whoever records a bill cannot pay it.
 */
@Service
public class Purchases {

    private final JdbcClient jdbc;
    private final Journal journal;
    private final CashRules cash;
    private final TaxSettings tax;
    private final TdsRegister tds;
    private final AuditTrail audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public Purchases(JdbcClient jdbc, Journal journal, CashRules cash, TaxSettings tax, TdsRegister tds, AuditTrail audit, Clock clock,
                     PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.journal = journal;
        this.cash = cash;
        this.tax = tax;
        this.tds = tds;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public UUID addSupplier(String name, String pan, boolean vatRegistered, String address) {
        CurrentUser.require();
        if (vatRegistered && (pan == null || pan.isBlank())) {
            throw new BusinessException(AccountingErrorCode.PAN_REQUIRED);
        }
        try {
            return tx.execute(s -> {
                UUID id = UuidV7.generate();
                Timestamp now = Timestamp.from(clock.instant());
                jdbc.sql("""
                                insert into suppliers (id, name, pan, vat_registered, address, created_at, updated_at)
                                values (:id, :name, :pan, :vat, :address, :now, :now)""")
                        .param("id", id).param("name", name).param("pan", pan == null || pan.isBlank() ? null : pan).param("vat", vatRegistered)
                        .param("address", address).param("now", now).update();
                audit.record("SUPPLIER_ADDED", "SUPPLIER", id, Map.of("name", name));
                return id;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(AccountingErrorCode.SUPPLIER_PAN_TAKEN);
        }
    }

    /**
     * Books a supplier's bill: the expense (or asset), input VAT when both sides are VAT-registered (otherwise the VAT
     * is part of the cost), and what is owed to the supplier.
     */
    public UUID recordBill(UUID supplierId, String billNumber, LocalDate billDate, String expenseAccount, String description,
                           BigDecimal taxable, BigDecimal vat, String tdsRule) {
        String actor = CurrentUser.require().id().toString();
        try {
            return tx.execute(s -> {
                var supplier = supplier(supplierId);
                boolean supplierVat = (Boolean) supplier.get("vat_registered");
                if (vat.signum() > 0 && !supplierVat) {
                    throw new BusinessException(AccountingErrorCode.INPUT_VAT_NOT_ALLOWED);
                }
                if (!jdbc.sql("""
                                select exists (select 1 from accounts where code = :c and active and not system and type in ('EXPENSE', 'ASSET')
                                               and code not like '11%')""").param("c", expenseAccount).query(Boolean.class).single()) {
                    throw new BusinessException(AccountingErrorCode.EXPENSE_ACCOUNT_INVALID);
                }
                if (tdsRule != null) {
                    rate(tdsRule);
                }
                boolean claimable = tax.current().vatRegistered() && vat.signum() > 0;
                UUID id = UuidV7.generate();
                Timestamp now = Timestamp.from(clock.instant());
                jdbc.sql("""
                                insert into bills (id, supplier_id, supplier_bill_no, bill_date, expense_account, description, taxable_amount, vat_amount,
                                                   total, tds_rule, status, recorded_by, created_at, updated_at)
                                values (:id, :supplier, :no, :date, :account, :description, :taxable, :vat, :total, :rule, 'UNPAID', :actor, :now, :now)""")
                        .param("id", id).param("supplier", supplierId).param("no", billNumber).param("date", billDate)
                        .param("account", expenseAccount).param("description", description).param("taxable", taxable).param("vat", vat)
                        .param("total", taxable.add(vat)).param("rule", tdsRule).param("actor", actor).param("now", now).update();
                String name = (String) supplier.get("name");
                List<Line> lines = new ArrayList<>();
                lines.add(Line.debit(expenseAccount, claimable ? taxable : taxable.add(vat)).memo(description));
                if (claimable) {
                    lines.add(Line.debit(VAT_RECEIVABLE, vat).memo("Input VAT, bill " + billNumber));
                }
                lines.add(Line.credit(ACCOUNTS_PAYABLE, taxable.add(vat)).party(SUPPLIER, supplierId, name));
                journal.post(new Entry(billDate, Kind.AUTO, "bill.recorded", id.toString(), billNumber, "Bill " + billNumber + " from " + name,
                        lines, actor, null, null));
                audit.record("BILL_RECORDED", "BILL", id, Map.of("supplier", name, "number", billNumber, "total", taxable.add(vat)));
                return id;
            });
        } catch (DuplicateKeyException ex) {
            throw new BusinessException(AccountingErrorCode.BILL_NUMBER_TAKEN);
        }
    }

    /** Pays a bill in full from a cash, bank or wallet account, withholding TDS under the bill's rule. Not by who recorded it. */
    public void payBill(UUID billId, String paymentAccount, LocalDate paidOn, String reference) {
        String actor = CurrentUser.require().id().toString();
        tx.executeWithoutResult(s -> {
            var bill = jdbc.sql("""
                            select b.supplier_id, b.supplier_bill_no, b.taxable_amount, b.total, b.tds_rule, b.status, b.recorded_by,
                                   p.name, p.pan from bills b join suppliers p on p.id = b.supplier_id where b.id = :id for update of b""")
                    .param("id", billId).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> new BusinessException(AccountingErrorCode.BILL_NOT_FOUND));
            if ("PAID".equals(bill.get("status"))) {
                throw new BusinessException(AccountingErrorCode.BILL_ALREADY_PAID);
            }
            if (actor.equals(bill.get("recorded_by"))) {
                throw new BusinessException(AccountingErrorCode.SAME_PERSON);
            }
            if (!jdbc.sql("select exists (select 1 from accounts where code = :c and active and code like '11%')").param("c", paymentAccount)
                    .query(Boolean.class).single()) {
                throw new BusinessException(AccountingErrorCode.PAYMENT_ACCOUNT_INVALID);
            }
            String rule = (String) bill.get("tds_rule");
            int rate = rule == null ? 0 : rate(rule);
            BigDecimal taxable = (BigDecimal) bill.get("taxable_amount");
            BigDecimal total = (BigDecimal) bill.get("total");
            BigDecimal withheld = taxable.multiply(BigDecimal.valueOf(rate)).divide(BigDecimal.valueOf(10_000), 2, RoundingMode.HALF_UP);
            UUID supplierId = (UUID) bill.get("supplier_id");
            String name = (String) bill.get("name");
            List<Line> lines = List.of(Line.debit(ACCOUNTS_PAYABLE, total).party(SUPPLIER, supplierId, name),
                    Line.credit(paymentAccount, total.subtract(withheld)),
                    Line.credit(TDS_PAYABLE, withheld).memo("TDS " + rule));
            cash.requireWithinCap(lines);
            journal.post(new Entry(paidOn, Kind.AUTO, "bill.paid", billId.toString(), reference, "Paid bill " + bill.get("supplier_bill_no") + " of " + name,
                    lines, actor, null, null, new Journal.Details(name, reference)));
            if (rule != null) {
                tds.withheld("bill:" + billId, SUPPLIER, supplierId, name, (String) bill.get("pan"), rule, rate, taxable, withheld, paidOn);
            }
            jdbc.sql("""
                            update bills set status = 'PAID', paid_by = :actor, paid_on = :on, payment_reference = :ref, tds_amount = :tds,
                                updated_at = :now, version = version + 1 where id = :id""")
                    .param("actor", actor).param("on", paidOn).param("ref", reference).param("tds", withheld)
                    .param("now", Timestamp.from(clock.instant())).param("id", billId).update();
            audit.record("BILL_PAID", "BILL", billId, Map.of("reference", reference, "tds", withheld));
        });
    }

    private Map<String, Object> supplier(UUID id) {
        return jdbc.sql("select name, vat_registered from suppliers where id = :id").param("id", id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> new BusinessException(AccountingErrorCode.SUPPLIER_NOT_FOUND));
    }

    private int rate(String rule) {
        return jdbc.sql("select rate_bps from tds_rules where code = :c and active").param("c", rule).query(Integer.class).optional()
                .orElseThrow(() -> new BusinessException(AccountingErrorCode.TDS_RULE_NOT_FOUND));
    }
}
