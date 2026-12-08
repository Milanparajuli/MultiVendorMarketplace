# Multi-tenancy, plan features, payment idempotency and edge cases

Status: proposal. It reconciles `docs/proposed-concept.txt` with the microservice platform already built
(`server/`). Where they differ, the built platform's rules win: one envelope, outbox and inbox events,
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
| Migrations | Flyway per schema, run at startup and at provisioning | Same, but across N databases |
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
4. **Isolate.** `common-tenancy` (platform-commons) wraps the DataSource. Every borrowed connection runs
   `set search_path to "t_<id>"`, and every returned connection is reset to an empty `no_tenant` schema. JPA,
   MyBatis and JdbcClient all share that DataSource, so none can skip it. Without a tenant context the query
   finds no tables and fails: it fails closed.
5. **Events.** Outbox events carry `tenantId`. The inbox sets the tenant before calling a handler. Schedulers
   (deadlines, expiry, outbox poller) loop over active tenants.
6. **Provisioning.** tenant-service publishes `tenant.provisioned`. Each service creates the schema and runs
   its Flyway migrations, then reports ready. A tenant goes ACTIVE only when every service is ready.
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

Duplicates come from four places, and each has its own guard.

1. **Client retries** (double click, timeout, offline sync). Every money-creating POST requires an
   `Idempotency-Key` header. The key is stored as `(tenant, user, key)` with a hash of the request, the
   response and a status, kept for 24 hours.
   - Same key, same body: the stored response is replayed (same status code).
   - Same key, different body: 422 `IDEMPOTENCY_KEY_REUSED`.
   - Same key while the first request is still running: 409 `REQUEST_IN_PROGRESS`.

   This lives in platform-commons, so other services can use it (checkout already uses `checkoutId`).
2. **The same real-world transfer claimed twice.** The provider transaction id is unique per
   `(tenant, method, external_reference)` while the payment is PENDING_VERIFICATION or VERIFIED. A rejected
   claim frees the reference. Two staff verifying at once: `update … where status = 'PENDING_VERIFICATION'`,
   so only one succeeds.
3. **Webhook redelivery** (Fonepay, eSewa, Khalti).
   - The signature is verified first. A bad signature gets 400 and a security log entry.
   - Events are deduplicated by the provider's event id.
   - The amount, currency, merchant and our order reference are checked against the pending payment.
   - The state changes once: PENDING → VERIFIED by compare-and-set. A repeat gets 200 and does nothing.
4. **Downstream effects.** Balance changes go to order-service as `payment.balance-changed` with a sequence
   number. Order-service ignores stale sequences, which is already built and tested.

Refunds lock the order's balance row and are capped at `verified − refunded`. A refund also needs a second
person to approve it. Nothing is edited or deleted; corrections are reversals.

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

**Payments**
- ○ All items in section 4.
- ○ A partial payment followed by a deadline cancels and leaves a refund due.
- ○ The verifier must not be the person who recorded the payment, or the customer.
- ○ A proof URL must use https.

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
- Payment endpoints will document `Idempotency-Key` as a required header, with the replay and conflict
  responses.

## 7. Order of work

1. `common-tenancy` in platform-commons:
   - tenant context, DataSource wrapper, per-tenant Flyway;
   - tenant-aware outbox, inbox and schedulers;
   - token `tid` check, entitlement cache and `@RequiresFeature`, the usage counters;
   - an idempotency-key module.
2. tenant-service: tenants, domains, plans, features, overrides, provisioning.
3. Retrofit auth, vendor, catalog, inventory, device and order: existing data becomes the HimalBazaar tenant.
   The gateway resolves the host.
4. payment-service, built tenant-aware from the start, with section 4.
5. Then finance (commission, VAT, settlement), returns, notifications, media, delivery.
