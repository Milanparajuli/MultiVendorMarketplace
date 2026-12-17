# Platform billing and IRD CBMS (design)

How the platform (super-admin) earns from marketplaces: plans billed for 1, 6 or 12 months, a daily order limit,
paid add-ons, and IRD CBMS sync as a paid service. Built so far: the daily order limit.

## What exists today
- Plans with `monthlyPrice`, features and limits (`ORDERS_PER_MONTH`, `MAX_VENDORS`, `MAX_PRODUCTS`); per-tenant overrides.
- No subscription, platform invoice or payment record. `READ_ONLY` status is set by hand.
- accounting-service marks each tenant invoice and credit note `cbms_status = PENDING` when CBMS is on. **Nothing sends them.**

## 1. Plan terms
- A plan has one price per term: 1, 6 and 12 months. The super-admin types each price; the screen shows the saving
  against monthly. Explicit prices avoid rounding surprises (suggested start: 6 months -8%, 12 months -17%).
- A subscription holds the plan, term, price agreed, start and end. A later price change applies at renewal.
- Upgrade: at once, charging the difference for the days left. Downgrade: at renewal.

## 2. Daily order limit
- New quota `ORDERS_PER_DAY` per plan, counted per Nepal day (Asia/Kathmandu). `QuotaCounter.claim` already does the
  atomic count; only the period key changes. The monthly limit can stay or be left empty.
- At 80% the tenant admin is notified. At 100% checkout refuses new orders until midnight.
- Refusal loses the tenant sales, worst during festivals. So the limit can be raised by an add-on (below),
  and cancelled orders do not give their place back (otherwise the limit is easy to game).

## 3. Paid add-ons
- Catalogue (super-admin): name, price per month, and what it grants: a feature, or extra limit
  (e.g. "+100 orders a day").
- Buying one writes a tenant override that expires with what was paid for. Entitlements already reach every service.
- First set: extra daily orders, CBMS sync, sponsored products, custom domain, bulk import.
- Priced for the months left in the current term, so everything renews on one date.

## 4. Invoices and payment
- tenant-service issues a platform invoice for each renewal or add-on, 7 days before it starts.
- Payment is recorded by the super-admin (bank or wallet reference). No money of tenants' customers passes through the platform.
- Unpaid: reminders at due, +3 days; after 7 days of grace the marketplace becomes `READ_ONLY` (shoppers cannot
  order). Recording the payment restores it. Never automatic termination.
- Platform revenue report: invoiced, received, overdue, by plan and add-on.

## 5. CBMS sync (add-on)
- Goods are sold by the stores, so each store's invoices go under **that store's** PAN and CBMS login; see
  [vat-and-store-invoices.md](vat-and-store-invoices.md). The bullet below covers the marketplace's commission and delivery invoices.
- Each marketplace sends **its own** invoices with its own seller PAN and CBMS username and password, entered by the
  tenant admin. The password is sealed like the mail password (`PqcBox`).
- A worker in accounting-service sends `PENDING` rows: bills to `/api/bill`, credit notes to `/api/billreturn`,
  in invoice order, never inside the request that created them.
- Outcomes: success → `SYNCED`; already exists (bill) → `SYNCED`; bad login or invalid data → `FAILED`, shown to the
  admin with a retry button, no automatic retry; referenced bill missing or no answer → retry with back-off.
- Invoices made before the add-on was bought are sent with `isrealtime = false`.
- Validate totals before sending: the test server is reported to accept wrong amounts.
- If the add-on lapses, unsent invoices stay queued and the admin is warned that they are not reaching IRD.

The field names and response codes come from unofficial client libraries. **Confirm them against IRD's current CBMS
technical document before coding, and ask IRD whether the billing software itself needs approval or listing.**

## Build order (each usable on its own)
1. Daily order limit and the 80% notice (small).
2. Terms, subscriptions, platform invoices, payments, reminders, read-only.
3. Add-ons.
4. CBMS adapter against IRD's test server, then live once a tenant has credentials.

## Decisions (2026-12-17)

Daily limit refuses orders (80% warning, add-on to raise it); 6 and 12 month discounts 8% and 17%; 7 grace days; CBMS is
an add-on, included in the top plan. Open for the accountant: whether the platform is VAT-registered. Goods VAT, store
invoices and store-wise CBMS: see [vat-and-store-invoices.md](vat-and-store-invoices.md).
