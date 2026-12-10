package com.multivendor.marketplace.accounting.ledger;

import com.multivendor.marketplace.accounting.AccountingErrorCode;
import com.multivendor.marketplace.accounting.ledger.Journal.Line;
import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * Nepal's limits on cash (cash in hand: accounts 111x), both set in tax settings because the law changes:
 * <ul>
 * <li>a cash payment above the expense limit (Income Tax Act 2058 s.21: Rs 50,000 at a time) is not
 * tax-deductible, so the entry is flagged for the tax return;</li>
 * <li>a cash transaction above the cap (Nepal Rastra Bank directive from 2026-01-15: Rs 5 lakh) must go through a
 * bank, so people cannot record one.</li>
 * </ul>
 */
@Component
public class CashRules {

    private final JdbcClient jdbc;

    public CashRules(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    record Limits(BigDecimal cashExpenseLimit, BigDecimal cashTransactionCap) {
    }

    /** Cash in hand, including petty cash (111x); banks are 112x and wallets 113x. */
    public static boolean isCash(String accountCode) {
        return accountCode.startsWith("111");
    }

    /** Cash, bank and wallet accounts (11xx): what makes a voucher a payment, receipt or contra. */
    public static boolean isMoney(String accountCode) {
        return accountCode.startsWith("11");
    }

    private Limits limits() {
        return jdbc.sql("select cash_expense_limit, cash_transaction_cap from tax_settings where id = 1").query(Limits.class).single();
    }

    /** Refuses lines that move more cash at once than the cap. For entries people record, never for events. */
    public void requireWithinCap(List<Line> lines) {
        BigDecimal cap = limits().cashTransactionCap();
        for (Line l : lines) {
            if (isCash(l.accountCode()) && l.debit().max(l.credit()).compareTo(cap) > 0) {
                throw new BusinessException(AccountingErrorCode.CASH_LIMIT_EXCEEDED);
            }
        }
    }

    /** A payment voucher paying more cash at once than the s.21 limit: the expense is not deductible. */
    public boolean overExpenseLimit(Journal.VoucherType type, List<Line> lines) {
        if (type != Journal.VoucherType.PV) {
            return false;
        }
        BigDecimal limit = limits().cashExpenseLimit();
        return lines.stream().anyMatch(l -> isCash(l.accountCode()) && l.credit().compareTo(limit) > 0);
    }
}
