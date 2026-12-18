# Multi-tenancy, plan features, payment idempotency and edge cases

Status: proposal. It reconciles `docs/proposed-concept.txt` with the microservice platform already built
(this repository). Where they differ, the built platform's rules win: one envelope, outbox and inbox events,
HTTP interface clients, JPA writes with MyBatis reads, and one database per service.

## 1. What we take from the proposed concept, and what we change

| Proposed concept | Decision | Why |
|---|---|---|
| Modular monolith, Spring events | Keep the microservices, outbox and inbox | Already built and tested. Events survive restarts; Spring in-memory events do not. |
| One shared schema with RLS on `tenant_id` | Schema per tenant, inside each service's own database (section 2) | One forgotten policy or `SET LOCAL` exposes another tenant. Per-schema isolation fails closed. |
| Redisson locks for stock and slots | Keep database row locks and `SKIP LOCKED` | The database is already the source of truth; a second lock system adds failure modes without adding safety. |
| `@CheckQuota` with a count query per call | Cached entitlements plus atomic usage counters (section 3) | No database or network call on the hot path. |
| Subdomains and custom domains per tenant | Adopt: the gateway resolves the host to a tenant | Needed for storefronts. |
| Fonepay dynamic QR with HMAC webhooks; manual screenshot verification | Adopt both in payment-service, with the idempotency rules of section 4 | The guide already has manual verification; webhooks add automatic verification. |
| Riders, GPS, OTP and photo proof of delivery, COD float | Later delivery-service | Order-service already records proof and failures. A rider app plugs into the same endpoints. |
| 13% VAT register, IRD export | finance-service | It depends on commission and settlement data. |
| Scheduled-service slots (bookings) | Later catalog and order extension | It needs a slot inventory model. Not in the current guide. |

## 2. Tenancy model

**A tenant is a business that runs its own marketplace on the platform.** It has its own domain or subdomain,
customers, vendors, catalogue, orders, payments and staff. HimalBazaar (`docs/working.txt`) becomes the first
tenant. The platform super-admin sits above all tenants. A tenant's admins manage its marketplace exactly as
the guide describes.

Why not "tenant = vendor": a customer's single order spans several vendors (guide 6.6). If each vendor's data
lived in a separate schema, one checkout would write to many schemas. The coupon split, payment and refund
would also cross isolation boundaries. Vendors stay a row-level concept inside a tenant, already guarded by
`VendorAccess`. Vendors can still have plans: section 3's engine works at both levels.

### Schema per tenant (chosen) vs database per tenant

| | Schema per tenant | Database per tenant |
|---|---|---|
| Connections | One pool per service | One pool per tenant per service: 8 services × N tenants |
| Isolation | Strong. A missing tenant context means no schema, so the query fails. | Strongest |
| Migrations | Liquibase per schema, run at provisioning, then in the background or on first use (see target-architecture.md §6) | Same, but across N databases |
| Backups and restores per tenant | `pg_dump -n tenant_x` | Native |
| Practical size | Thousands of tenants per cluster | Tens to hundreds |

**Decision:** schema per tenant. A tenant's routing entry is `(datasource, schema)`. A large tenant can later
get its own database by changing that entry, without code changes.

### How it works

1. **Resolve.** The gateway maps `Host` to a tenant. It uses tenant-service's domain table, cached in the
   gateway and invalidated by events. Unknown hosts get 404. The gateway strips any incoming `X-Tenant-Id`
   and sets its own.
2. **Authenticate.** Users belong to a tenant, so the same email can exist in two marketplaces. auth-service
   puts `tid` in every token. Services reject a token whose `tid` differs from the request's tenant
   (`TENANT_MISMATCH`, 403). Super-admin tokens carry no `tid` and only work on `/api/v1/platform/**`.
3. **Status.** Each service checks the tenant's status from the same cache as entitlements: SUSPENDED blocks
   all calls; OVERDUE blocks writes except billing. No database call is needed.
4. **Isolate.** Each marketplace has its own database (`mvm_t_<id>`); no database holds two marketplaces'
   records. The shared libraries' tenancy support (shared-persistence `TenantRoutingDataSource`) wraps the
   DataSource: every borrowed connection comes from the current marketplace's pool, to its own database, with
   `search_path` set to the service's schema there (`order_service`, owned by order-service's login only).
   Without a marketplace the connection goes to the service's own database, schema `no_tenant` (empty), so the
   query finds no tables and fails: it fails closed. JPA, MyBatis and JdbcClient all share that DataSource.
5. **Events.** Outbox, inbox and job state are in the marketplace's database, next to its data, so an event
   commits with the change. Outbox events carry `tenantId`; the inbox sets the marketplace before calling a
   handler. The relay delivers a marketplace's events right after they commit and sweeps every marketplace every
   30 s; sweeps, purges and job runs close their connections when done.
6. **Provisioning.** tenant-service creates the marketplace's database (CREATEDB is its login's only extra
   right) and grants each service's login CONNECT and CREATE on it, then publishes `tenant.created`. Each
   service creates its schema there, runs its Liquibase changelog, then reports ready. A tenant goes ACTIVE only
   when every service is ready.
   A connection remembers the marketplace it was opened for; SQL on it while another marketplace is current
   (code that switched marketplace inside a transaction) is refused rather than run in the wrong database.

   Compared with stancl/tenancy (Laravel), the same steps in this system:

   | stancl/tenancy | Here |
   |---|---|
   | Identification middleware (subdomain, domain, request data) | Next.js sends `X-Tenant: <id of the subdomain's marketplace>`; custom domains by host; the gateway resolves the id and overwrites `X-Tenant-Id` |
   | `tenancy()->initialize()` | `TenantFilter`: token's marketplace must match, status checked, `TenantContext` set |
   | `DatabaseTenancyBootstrapper` | `TenantRoutingDataSource`: the marketplace's own database, the service's schema in it |
   | `TenantCreated` → CreateDatabase, MigrateDatabase, Seed | tenant-service creates the database → `tenant.created` → each service migrates and seeds its schema, reports ready |
   | `tenancy()->run()`, tenant-aware queues | `TenantContext.run`; events carry the marketplace; jobs run per marketplace |
   | `tenants:migrate` | every marketplace migrated at each start; catch-up for missed ones |
   | `DeleteDatabase` on delete | not automatic: a terminated marketplace's database is kept (records retention) |

7. **Caches and keys.** Every cache key and lock key starts with the tenant id. Order numbers are per tenant
   (`HB-1001` in each marketplace).

New service: **tenant-service**. It owns tenants, domains, plans, features, quotas, overrides, subscriptions
and billing state. Only the super-admin uses it.

## 3. Plan features without slowing every request

### Model

- `features`: a fixed catalogue in code (`Feature` enum), e.g. `COUPONS`, `CASH_ON_DELIVERY`,
  `CUSTOM_DOMAIN`, `RIDER_FLEET`, `VENDOR_STAFF`, `PRODUCT_VARIANTS`, `REPORTS_EXPORT`, `API_ACCESS`.
- `quotas`: `MAX_VENDORS`, `MAX_PRODUCTS`, `MAX_STAFF`, `ORDERS_PER_MONTH`, `STORAGE_MB`.
- `plans`: a set of features and a limit for each quota. Editable by the super-admin, never by code.
- `tenant_overrides`: the super-admin can switch a feature on or off for one tenant (trial, deal) or raise a
  limit. The override has an optional expiry.
- **Effective entitlements** = plan, then overrides. They are resolved by tenant-service into one immutable
  snapshot `{tenantId, version, featureBits, limits, status}`.

### Fast checks

- Each service keeps the snapshots in memory (Caffeine). A check is a map lookup plus a bit test: well under a
  microsecond, with no network or database call.
- On a cache miss, the service loads the snapshot from tenant-service's internal API once.
- When a plan or override changes, tenant-service publishes `tenant.entitlements-changed {tenantId, version}`
  to every service. Each service drops the old snapshot. The version stops a late event from restoring older
  rights. A 10-minute maximum age is the safety net if an event is lost.
- If tenant-service is down, services keep the last known snapshot. A tenant never seen before gets 503 rather
  than a guess.
- Endpoints declare their feature with `@RequiresFeature(Feature.COUPONS)`. One interceptor enforces it with
  403 `FEATURE_NOT_IN_PLAN`, and Swagger shows it in the operation description. The gateway can also refuse
  whole route groups early, but each service still checks: defense in depth.
- The frontend calls `GET /api/v1/tenant/entitlements` once per session to hide what the plan does not
  include.

### Quotas: counted at the write, not cached

A cached count would let two concurrent writes both pass. Each service keeps a `usage` row per quota in the
tenant schema and claims it in the same transaction as the insert:

```sql
update usage set used = used + 1 where quota = 'MAX_PRODUCTS' and used < :limit returning used
```

No row returned means 422 `QUOTA_EXCEEDED`, with the limit in the message and an upgrade hint for the UI.
Deletes give the unit back. Monthly quotas key the row by month.

### Downgrades

Nothing is deleted. Data above a new limit stays readable. New creation is refused until usage is below the
limit. Disabled features hide their endpoints, but past records (for example, coupon history) remain visible
to staff.

## 4. Payment idempotency (payment-service)

Built for eSewa (ePay v2) and Khalti (KPG-2). The rule behind all of it: **only the provider's status API
marks a payment paid** (eSewa's transaction status, Khalti's lookup). What the customer's browser brings back
only triggers that check.

Duplicates come from five places, and each has its own guard.

1. **Client retries** (double click, timeout, offline sync). Starting a payment and recording a refund require
   an `Idempotency-Key` header, stored per caller in the marketplace's schema with a SHA-256 of the request,
   kept for 24 hours.
   - Same key, same body: the stored response is replayed, with `Idempotent-Replayed: true`.
   - Same key, different body: 422 `IDEMPOTENCY_KEY_REUSED`.
   - Same key while the first request is still running: 409 `REQUEST_IN_PROGRESS`. A claim left by a crashed
     instance is taken over after two minutes.
   - A failed request keeps nothing, so it can be retried with the same key.
2. **Two payments for one order.** At most one open attempt per order (unique partial index). A new start
   with the same provider returns the open one. Switching provider first asks the provider about the open
   one: paid → credited; pending, ambiguous or unreachable → 409 `PAYMENT_IN_PROGRESS`; not found, failed or
   past its time → replaced (SUPERSEDED). A replaced attempt is still watched, and if it turns out to be paid
   it is credited and flagged; the order then shows a refund due.
3. **The same provider transaction claimed twice.** One credit per `(provider, provider transaction id)`
   (unique index). A second attempt reporting the same transaction is flagged for review, never credited.
4. **Callback replays and forgeries.** Every return is recorded (append-only). eSewa's HMAC-SHA256 signature
   is checked in constant time, over signed fields that must include the reference, amount, status and
   product code; a bad one is 422 and recorded. Khalti's return is unsigned, so only its `pidx` is used.
   Either way the status API decides, under a row lock, so a replay changes nothing. The amount credited is
   the amount the provider reports; a different amount is credited as received and flagged.
5. **Downstream effects.** Balance changes go to order-service as `payment.balance-changed` with absolute
   totals and a sequence number. Order-service ignores stale sequences.

**Unclear outcomes.** eSewa's AMBIGUOUS/PENDING, Khalti's Pending, timeouts, 5xx and unexpected answers never
close a payment. Background checks follow a backoff (1m, 2m, 5m, 10m, 30m, 1h, 3h, 6h), claimed with `SKIP
LOCKED` and a lease so several instances share the work. After 72 hours unresolved, finance is asked to review;
after 30 days the checks stop. Finance can recheck any payment, even a closed one.

**Provider outages.** A circuit breaker per provider and environment opens after 3 transport failures, 5xx or
429 answers, for 60 seconds. While open, the provider is not called, `GET /payments/methods` shows it as
unavailable, and customers can pay the same order with the other provider. A rejected merchant key (401/403)
does not open the circuit; it is the marketplace's set-up to fix.

**Merchant keys.** Each marketplace enters its own eSewa and Khalti keys. They are encrypted with AES-256-GCM
under a per-marketplace data key, itself wrapped by `PAYMENT_MASTER_KEY`. They are write-only (only the last
four characters are shown) and versioned: an attempt keeps the key it started with, so rotating never breaks
a payment in flight. Sandbox keys are refused in production.

**Manual methods.** Bank transfer and QR: the customer pays outside the app using the marketplace's account or
QR (`GET /api/v1/payments/manual/instructions`) and reports it with the reference (`POST
/api/v1/payments/manual`, Idempotency-Key). Cash on delivery: staff record what the courier handed over. Either
way it is SUBMITTED until a second person checks the statement or the cash and verifies it with the amount that
actually arrived (`/api/v1/admin/payments/manual/{id}/verify` or `/reject`). Only then does the balance change
and order-service hear about it. At most 3 reports wait per order.

**Refunds** are made in the provider's merchant portal and recorded here with its reference. A second person
must approve one before it changes the balance. Each is capped at what that payment brought in, checked under
a row lock. Nothing is edited or deleted.

## 5. Edge cases

✓ = built and tested · ○ = planned in the service named.

**Tenancy**
- ○ A request for tenant A carrying a token from tenant B is refused (tenancy).
- ○ A pooled connection never keeps the previous tenant's `search_path`, because it is reset on return
  (tenancy).
- ○ A suspended tenant is blocked within seconds of the event, or within the 10-minute maximum age (tenancy).
- ○ A custom domain is verified by a DNS TXT record before it routes. A taken subdomain is refused (tenant).
- ○ Provisioning that fails halfway is retried per service; the tenant is not ACTIVE until every service is
  ready (tenant).
- ○ A plan downgrade below current usage keeps the data and blocks new creation (tenant).

**Catalogue and stock**
- ✓ The same SKU cannot exist twice for a vendor.
- ✓ Drafts are invisible to customers.
- ✓ A prohibited term is caught at submission.
- ✓ The last unit goes to exactly one customer under concurrency.
- ✓ An unpaid hold expires and returns to sale.
- ✓ Late, repeated or out-of-order stock events never settle a line twice.
- ✓ An abandoned checkout releases its hold.

**Cart and checkout**
- ✓ A price change after an item was added is shown, and the old total is refused (`PRICE_CHANGED`).
- ✓ Insufficient stock, unavailable products and an empty cart are refused.
- ✓ Quantity is limited to 1–100 per line and 50 lines per cart.
- ✓ A double submit returns the same order: `checkoutId`, with a unique constraint as the final guard.
- ✓ Another customer's address cannot be used.
- ✓ Coupons: minimum value, dates, per-customer limit, total limit under concurrency (row lock), freed when
  the whole order is cancelled.
- ✓ The coupon split adds up to the paisa.

**Orders**
- ✓ A vendor's rejection lowers the total by that part's net value.
- ✓ The combined status follows guide 7.3.
- ✓ A prepaid order cannot be dispatched before it is fully paid.
- ✓ COD has no payment deadline; the database refuses to give it one.
- ✓ The payment deadline and the acceptance deadline cancel automatically. They are safe across several
  instances (`SKIP LOCKED`).
- ✓ Delivery needs proof. A failure needs a reason and who bears the cost. A reattempt and a return to the
  vendor are recorded.
- ✓ The customer cannot cancel after dispatch.
- ✓ History is append-only, enforced by database triggers.
- ✓ Overpayment after cancellation shows as a refund due.

**Payments (eSewa, Khalti)**
- ✓ A retried start (same Idempotency-Key) returns the same payment; a reused key with another body is refused.
- ✓ Eight simultaneous starts for one order create one payment.
- ✓ The same payment confirmed through the return, a replayed return, "check again" and the background check
  is credited once.
- ✓ A forged or tampered eSewa return is refused and recorded; a genuine "COMPLETE" return is not trusted
  while the status API says PENDING.
- ✓ An answer about another transaction is not believed.
- ✓ Ambiguous answers, timeouts and 5xx keep the payment open; after 72 hours finance is asked to review, and
  a later success is credited without the customer.
- ✓ An expired payment found paid later (finance recheck) is credited and flagged.
- ✓ One provider transaction is never credited to two payments.
- ✓ A Khalti amount that differs from the order is credited as received and flagged.
- ✓ A provider that keeps failing is skipped (circuit breaker) and shown unavailable; the other one works.
- ✓ An open payment is replaced only when the provider confirms it was not paid; the replaced one is watched,
  and if paid it is credited and flagged.
- ✓ Only the customer's own, payable, online-method orders can be paid; the return address must be one of
  the marketplace's storefront origins; Khalti's Rs 10 minimum is enforced.
- ✓ Turning a provider off in the plan stops new payments but still confirms payments already made.
- ✓ Merchant keys are encrypted, never returned, and rotated without breaking payments in flight.
- ✓ Refunds need a second person and never exceed what was received.
- ✓ Manual methods (bank transfer, QR, COD collection): the verifier must not be the person who recorded the
  payment, or the customer; a proof URL must use https.
- ✓ A reference (bank, QR trace, cash receipt) is counted once, ignoring case and punctuation; a rejected one
  may be reported again.
- ✓ A transfer reported just before the payment deadline does not lose the order: the deadline and the stock
  hold move to "now + ORDER_VERIFICATION_WINDOW" (48 h by default), once per order, so false reports cannot hold
  stock for ever. If the hold has already ended, the report is refused, not accepted for an order that is gone.
- ✓ The verified amount is what arrived, not what was reported; refunds work for manual payments too, and on
  a cash-only plan.

**Security**
- ✓ Non-members get 404, never 403, so a store's existence does not leak.
- ✓ Internal APIs are not routed by the gateway.
- ✓ An event's source must match the caller's service identity.
- ✓ Payout numbers are encrypted and masked.
- ○ Rate limits per tenant as well as per IP (gateway).

## 6. Swagger

- Every service's public API is in the gateway's Swagger UI at `/docs`, including order-service.
- Tenancy will add, on every operation:
  - the tenant header (set by the gateway; documented for direct calls in development);
  - `TENANT_MISMATCH`, `TENANT_SUSPENDED` and `FEATURE_NOT_IN_PLAN` in the error list;
  - the feature an endpoint needs, in its description.
- Payment endpoints document `Idempotency-Key` as a required header, with the replay and conflict
  responses.

## 7. Background jobs per marketplace

Recurring work (order payment and acceptance deadlines, expiring stock holds, payment reconciliation,
idempotency cleanup, later settlement batches) must run for every marketplace, on a schedule the super-admin
can change for each one. The data belongs to the services, so the jobs stay there; when they run is decided in
one place.

- **Jobs live in their service.** A `TenantJob` bean has a key (`order.payment-deadlines`), the marketplace
  statuses it runs in (default ACTIVE and OVERDUE; deadlines and reconciliation also run while SUSPENDED, so held
  stock and payments in flight are not stuck), and optionally a plan feature it needs. The shared job endpoint
  runs it for the marketplace in `X-Tenant-Id` within a time and item budget and answers `SUCCEEDED`, `SKIPPED`
  or `FAILED`, always with HTTP 200. Scope `jobs.run`.
- **Skip, never refuse.** A job outside the plan, paused, for a marketplace in the wrong status, or already
  running (a lease in `job_state`) is SKIPPED with the reason. A background run has nobody to show a 403 to,
  and failing it would raise alarms for something that is correct. APIs that a person calls still refuse.
- **scheduler-service** (own database, platform level) keeps one row per marketplace and job: schedule override
  (interval or 6-field cron in the marketplace's `TIME_ZONE` setting, checked against the job's minimum gap),
  pause with reason and optional end, next run, last outcome, failures in a row. Marketplaces come from
  tenant-service every minute; one that is closed gets no runs, one that opens gets its jobs immediately.
- **Claiming.** Due rows are claimed with `FOR UPDATE SKIP LOCKED` and a lease (the longest timeout plus a
  minute), with a cap on calls in flight per service. A crashed instance's claims come back when the lease runs
  out; its unfinished runs are marked ABANDONED.
- **What comes next.** Work left → again in 1 s. Done or skipped → next slot by the schedule (a missed slot is
  run once, not once per slot). Failed or unreachable → backoff 30 s … 1 h, but never later than the schedule;
  flagged to the super-admin after 3 failures in a row.
- **Fallback if the scheduler is down.** Each run tells the service when the next one is expected. If none
  arrives 5 minutes after that, the service runs the job itself on its own timer, with the same checks.
  Pauses are pushed to the services (retried until delivered), so the fallback respects them too.

## 8. Order of work

1. Tenancy support in the shared libraries (then `platform-commons`, now shared-kernel and shared-persistence):
   - tenant context, DataSource wrapper, per-tenant Liquibase (SchemaMigrator);
   - tenant-aware outbox, inbox and schedulers;
   - token `tid` check, entitlement cache and `@RequiresFeature`, the usage counters;
   - an idempotency-key module.
2. tenant-service: tenants, domains, plans, features, overrides, provisioning.
3. Retrofit auth, vendor, catalog, inventory, device and order: existing data becomes the HimalBazaar tenant.
   The gateway resolves the host.
4. payment-service, built tenant-aware from the start, with section 4.
5. Then finance (commission, VAT, settlement), returns, notifications, media, delivery.
