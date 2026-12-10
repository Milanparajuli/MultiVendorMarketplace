package com.multivendor.marketplace.accounting.ledger;

/** Codes of the accounts the system posts to (seeded in the tenant migration; never renumbered). */
public final class Accounts {

    public static final String BANK = "1120";
    public static final String VAT_RECEIVABLE = "1310";
    public static final String STORE_PAYABLES = "2110";
    public static final String CUSTOMER_ADVANCES = "2120";
    public static final String ACCOUNTS_PAYABLE = "2130";
    public static final String VAT_PAYABLE = "2210";
    public static final String TDS_PAYABLE = "2220";
    public static final String RETAINED_EARNINGS = "3210";
    public static final String COMMISSION_INCOME = "4110";
    public static final String DELIVERY_INCOME = "4120";
    public static final String PROMOTION_EXPENSE = "5110";

    /** Sub-ledger party types. */
    public static final String VENDOR = "VENDOR";
    public static final String CUSTOMER = "CUSTOMER";
    public static final String SUPPLIER = "SUPPLIER";

    private Accounts() {
    }
}
