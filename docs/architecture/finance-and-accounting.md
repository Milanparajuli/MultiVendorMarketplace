# Finance and accounting (Nepal)

Design for store earnings, settlement and payouts (`finance-service`) and the books (`accounting-service`),
following `docs/working.txt` chapters 10–14 and Nepal practice. Decisions taken with the product owner on
2026-12-10:

| Question | Decision |
|---|---|
| VAT model | **Agent.** Stores are the sellers of the goods; their sales are not marketplace revenue. The marketplace's own supplies are its **commission** (to stores) and **delivery** (to customers), and it charges VAT on those. |
| TDS | Withheld on payouts to stores at a **configurable, dated rate** (e-commerce operator withholding, Income Tax Act s.95A as amended by the Finance Act 2082; reported as 1%, to be confirmed by the marketplace's auditor). |
| IRD billing | IRD-format tax invoices, credit notes, Sales and Purchase Books and the IRD materialised-view columns. The CBMS sync adapter exists but is **off** until IRD issues credentials. |
| Services | `finance-service` (8093) for store money, `accounting-service` (8094) for the books. |

> Every rate, threshold and due date below is **data with an effective date**, never code: Nepal's figures change
> with each year's Finance Act, and the published secondary sources disagree. The marketplace's accountant must
> confirm them in *Accounting → Tax settings* before going live.

## Calendar

- The fiscal year runs **Shrawan 1 to Ashadh end** (Bikram Sambat). Periods are the 12 BS months.
- Dates are stored in UTC instants and AD dates; every document and report also shows the **BS date**, converted
  in Nepal time (UTC+05:45) from a month-length table held in `accounting-service` (BS 2070–2100).
- VAT returns and TDS deposits are due by the **25th of the following BS month** (configurable).
- **Order numbers** follow the fiscal year: `2083/84-000001`, `2083/84-000002`, …, starting again at 1 on
  Shrawan 1 (`2084/85-000001`); a store's part adds a letter (`2083/84-000001-A`). order-service keeps a counter per
  fiscal year and the Shrawan 1 dates in `NepalFiscalYear` (2070–2088; extend the table with the calendar). Orders
  placed before this keep their `HB-1001` numbers.

## Money in one order (agent model)

For an item with selling price `P` (line total), marketplace coupon share `D`, commission rate `r`:

| Party | Amount |
|---|---|
| Customer pays for the item | `P − D` |
| Commission (marketplace income, excl. VAT) | `C = round(P × r)`, on the price **before** a marketplace-funded coupon (guide 10.3) |
| VAT on commission, charged to the store | `round(C × 13%)` if the marketplace is VAT-registered, on the commission invoice |
| Store earns | `P − C − VAT on C` (minus a store-funded coupon, which also lowers `P` for commission: guide 10.4) |
| TDS withheld at payout | `round(payout × TDS rate)`, deposited with IRD; the store claims it against its own tax |
| Delivery charge | marketplace income; VAT-inclusive when the marketplace is VAT-registered (checkout never adds VAT on top) |

Rounding is half-up to the paisa; commission is computed once, by order-service, and carried in events so finance
and accounting can never disagree.

## finance-service (8093): store money

Owns: `earnings` (one row per delivered order line), `earning_adjustments` (returns, corrections, penalties),
`vendor_holds`, `settlements` and `settlement_lines`, `payouts`, `finance_settings` (cycle, minimum payout, TDS
rule), and the store's running balance.

**Stages** (guide 10.6): `PENDING` (ordered, not delivered) → `ON_HOLD` (delivered, return window open, or the
order not yet fully paid) → `ELIGIBLE` → `IN_SETTLEMENT` (locked to one settlement: unique constraint) → `PAID`.
A return before settlement reverses the earning (`REVERSED`); after payout it becomes a negative adjustment
carried into the next settlement (guide 11.6). Background job `finance.release-held-earnings` moves `ON_HOLD` to
`ELIGIBLE` once the window has passed, the order is paid and no return is open.

**Settlement** (guide 12): finance prepares a run for a period (all stores, or one) → each store gets a statement:
sales, store-funded discounts, commission, VAT on commission, adjustments, TDS, carried-forward negative balance,
net payable → **approved by a different person** → payouts recorded per store with method, bank reference, date
and the person (full, partial or failed; a failure returns the amount to the payable). Stores that are suspended,
have an unverified payout account, or a payout account changed within the cool-off period are **held** with the
reason. A negative net carries forward; nothing is ever edited after approval: corrections are adjustments in a
later settlement.

**Golden control** (guide 12.7): `GET /api/v1/admin/finance/reconciliation` compares the sum of store balances with
accounting's *Vendor payables* account.

Publishes `finance.settlement-approved` and `finance.payout-recorded` / `finance.payout-failed`; consumes
`order.placed`, `order.vendor-order-delivered`, `order.vendor-order-status-changed`, `order.return-received`,
`order.paid-in-full`, `vendor.status-changed`.

Vendor permission: `VIEW_FINANCE` (seller centre *Earnings*); back office: `ADMIN` and `FINANCE` roles.

## accounting-service (8094): the books

Owns: chart of accounts, fiscal years and periods, journal entries and lines (append-only; a database trigger
refuses updates and deletes), tax settings, invoices and credit notes, the Sales Book and Purchase Book,
suppliers and bills, TDS register, period closes, and the CBMS sync queue.

**Chart of accounts** (seeded per marketplace, editable below the fixed control accounts):

| Code | Account | Type |
|---|---|---|
| 1110 | Cash in hand | Asset |
| 1120 | Bank accounts | Asset |
| 1130 | eSewa wallet | Asset |
| 1131 | Khalti wallet | Asset |
| 1140 | Cash with riders (COD in transit) | Asset |
| 1310 | VAT receivable (input VAT) | Asset |
| 1320 | Advance tax / TDS deducted by others | Asset |
| 2110 | Store payables | Liability (control) |
| 2120 | Customer advances and refunds due | Liability (control) |
| 2130 | Accounts payable (suppliers) | Liability (control) |
| 2210 | VAT payable (output VAT) | Liability |
| 2220 | TDS payable | Liability |
| 3110 | Share capital | Equity |
| 3210 | Retained earnings | Equity |
| 4110 | Commission income | Income |
| 4120 | Delivery income | Income |
| 4190 | Other income | Income |
| 5110 | Promotion expense (marketplace-funded coupons) | Expense |
| 5120 | Delivery and courier expense | Expense |
| 5130 | Payment gateway charges | Expense |
| 5140 | Bank charges | Expense |
| 5210 | Salaries and wages | Expense |
| 5220 | Office rent | Expense |
| 5230 | Hosting, software and SMS | Expense |
| 5290 | Other operating expenses | Expense |

Office accounts added by tenant migration V2 (codes: 111x cash in hand, 112x banks, 113x wallets; open one
account per bank account, e.g. 1121):

| Code | Account | P&L heading |
|---|---|---|
| 1111 | Petty cash | — |
| 1210, 1220, 1230 | Advances to staff; prepaid expenses; deposits (rent, utilities) | — |
| 1510–1540 | Fixed assets by Income Tax Act Schedule 2 pool: A buildings 5%, B computers, furniture and office equipment 25%, C vehicles 20%, D other 15% | — |
| 1590 | Accumulated depreciation (credit balance) | — |
| 2140, 2150, 2160 | Salaries payable; Social Security Fund payable (31% of basic: 11% employee, 20% employer); accrued expenses | — |
| 2230 | TDS payable on salaries, rent and fees withheld by voucher (2220 stays the TDS register's) | — |
| 5211–5215 | Allowances and Dashain festival allowance; employer's SSF 20%; staff welfare; training; gratuity and leave | Staff costs |
| 5231–5234, 5240–5249, 5251, 5252 | Electricity; water; telephone and internet; postage; printing and stationery; repairs (s.16: within 7% of the pool); fuel; travel; cleaning and security; board meeting allowance; audit fee; legal and professional; renewal, registration and local taxes; insurance; guest entertainment; newspapers | Office and administrative expenses |
| 5250 | Advertisement and marketing | Selling and marketing |
| 5253, 5254 | Donations (deductible only to approved bodies within the s.12 limit); fines and penalties (never) — marked **not tax-deductible** | Office and administrative expenses |
| 5260, 5270 | Depreciation (book; the tax return uses the pools); interest on loans | Depreciation; Finance costs |

Each account has a P&L heading (`report_group`) and a `tax_deductible` flag; the profit and loss statement shows
expenses by heading and the amount the tax return adds back (non-deductible accounts plus flagged cash payments).

**Automatic entries** (idempotent on the source event id; every entry carries its source document):

| Event | Debit | Credit |
|---|---|---|
| Customer payment verified (eSewa, Khalti, bank, QR, cash) | Wallet / bank / cash | Customer advances |
| Store's part delivered | Customer advances (`P − D`), Promotion expense (`D`) | Store payables (`P − C`), Commission income (`C`) |
| First delivery of an order with a delivery charge | Customer advances | Delivery income, VAT payable (if registered) |
| Return received (refund due) | Store payables, Commission income | Customer advances (refund due), Promotion expense |
| Refund paid | Customer advances | Wallet / bank / cash |
| Settlement approved: commission invoice | Store payables | VAT payable (VAT on commission) |
| Payout recorded | Store payables | Bank, TDS payable |
| Supplier bill | Expense, VAT receivable | Accounts payable |
| Supplier paid | Accounts payable | Bank, TDS payable (if TDS applies) |
| VAT / TDS deposited with IRD | VAT payable (− VAT receivable) / TDS payable | Bank |

Customer advances and Store payables are control accounts with a balance per party (order, store). A debit balance
on an order means the customer still owes (COD before collection) and on a store that it owes the marketplace
(returns after payout); the balance sheet shows those as receivables, separately from the credit balances.

**Vouchers (Nepal practice)**: every entry, automatic or manual, is one of four voucher types, decided by its lines,
and numbered in its own gap-free series per fiscal year (`PV-2083/84-000001`):

| Type | When | Example |
|---|---|---|
| Payment voucher (PV) | cash, bank or wallet (11xx) credited | rent paid, payout to a store, supplier paid |
| Receipt voucher (RV) | 11xx debited | capital brought in, a customer's payment |
| Contra voucher (CV) | only 11xx accounts, both sides | petty cash topped up, cash deposited in the bank |
| Journal voucher (JV) | no 11xx account (or both sides with others) | accruals, depreciation, commission earned at delivery |

A person's voucher is prepared as a type, which must match its lines; payment and receipt vouchers name whom the
money went to or came from, and may carry the cheque or transfer number. Vouchers are balanced, posted to an open
period, **approved by a second person**; corrections are reversing entries, never edits (guide 13.7). The printed
voucher has the BS date, the amount in words and Prepared / Checked / Approved signature lines.

**Cash limits** (tax settings, because the law changes): a cash-in-hand (111x) payment above `cash_expense_limit`
(Income Tax Act s.21: Rs 50,000 at a time for a business with turnover above Rs 20 lakh; the Economic Bill 2026
proposed Rs 25,000) is posted but flagged as not deductible; a cash transaction above `cash_transaction_cap`
(Nepal Rastra Bank, from 2026-01-15: Rs 5 lakh) cannot be recorded by a voucher or bill payment. Events from other
services are never refused.

**Periods**: closing a BS month checks the trial balance and the golden controls, then locks it; nothing posts
into a closed period. Closing the fiscal year moves the result to retained earnings. Reopening needs a reason and
the `ADMIN` role and is audited.

**Reports**: trial balance, general ledger per account, profit and loss, balance sheet, cash-flow view (guide 14),
marketplace money vs. money held for stores and customers (guide 14.6), all for any period or BS date range.

## IRD tax invoices

- Issued by the marketplace for **commission** (to each store, one per approved settlement, buyer PAN required) and
  **delivery** (to the customer, at the order's first delivery). Stores invoice their own goods.
- Number: `<prefix>-<FY>-<sequence>`, e.g. `HB-2082/83-000123`, gap-free per fiscal year (allocated under a row
  lock in the same transaction as the invoice).
- Content: *Tax Invoice* heading; seller name, address, PAN; buyer name, address, PAN; invoice date in BS and AD;
  lines (description, quantity, rate, amount); taxable amount, VAT 13%, total; amount in words (Nepali system:
  lakh, crore); payment method; who entered it.
- Printing: the first print is the original; later prints say *Copy of original (n)* and are counted.
- Never deleted: cancellation keeps the number with a reason; returns and corrections use **credit notes** that
  reference the original invoice.
- **Sales Book** and **Purchase Book** per period in the IRD layout, a **VAT return summary** (output VAT − input
  VAT), and the **IRD materialised view** columns (Fiscal_Year, Bill_no, Customer_name, Customer_pan, Bill_Date,
  Amount, Discount, Taxable_Amount, Tax_Amount, Total_Amount, Sync_with_IRD, IS_Bill_Printed, Is_Bill_Active,
  Printed_Time, Entered_By, Printed_By, Is_realtime, Payment_Method, VAT_Refund_Amount, Transaction_Id).
- **CBMS**: every invoice and credit note is queued for sync; the adapter posts them when `CBMS_ENABLED` and IRD
  credentials are set, retries with back-off and records `Sync_with_IRD`. Off by default.

## TDS

- **Rules** (dated): code, description, rate, basis, the account it credits. Seeded: e-commerce operator payment
  to sellers (s.95A, 1%), service fee to a VAT-registered supplier (1.5%), rent (10%), all to be confirmed.
- Applied at payout (stores) and at supplier payment (bills marked with a rule).
- **TDS register** per BS month: payee, PAN, rule, gross, TDS, date: the data for the IRD e-TDS upload; depositing
  it records the challan number and date.

## Build order

1. Events: order-service and payment-service publish the money facts above.
2. accounting-service: calendar, chart, journal engine and automatic entries, reports, periods.
3. finance-service: earnings, holds, settlement, payouts, TDS, reconciliation.
4. Invoices, credit notes, books, VAT summary, bills, TDS register, CBMS adapter.
5. Frontend: seller *Earnings*; back office *Finance* and *Accounting*.
6. Reports and dashboards; then uploads, brands, replacements, support and disputes; then integrations needing
   credentials (SMS, provider refund APIs, web push, Redis rate limits, key rotation, a broker).
