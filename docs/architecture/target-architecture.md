# Target architecture, revision 2 (approved 2026-12-16)

Revision 1 kept the current service layout. You asked for your document's choices back:
**accounting inside finance, one `mvm_platform` database, database roles per marketplace, and your service list.**
You also set three requirements: **nothing may fail half-way, tenant-service must reliably reach every other
service, and the super-admin must be able to set up and run marketplaces from the console.** This revision does
all of that. Risks found in the code are in [production-readiness-audit.md](production-readiness-audit.md).

Already done (kept): Liquibase with a per-schema change history, an advisory lock per schema, background roll-out and
migration on first use (`SchemaMigrator`, `MarketplaceMigrations`; commit `4a7f2bf`).

---

## 1. Fixed decisions
| # | Decision |
|---|---|
| D1 | **One PostgreSQL database per marketplace** `mvm_t_<slug>` (`-` becomes `_`: `my-shop` → `mvm_t_my_shop`; a slug cannot change, at most 40 characters), **one schema per service** inside it. No table ever holds two marketplaces' business records. |
| D1a | **Database-per-marketplace only, no schema-per-tenant anywhere.** Exactly two kinds of database: `mvm_platform` and `mvm_t_<slug>`. A schema always means *a service* (`order_service`, `auth_platform`), never a tenant. The super-admin is not a tenant: its data is in `mvm_platform`, not in a `platform` schema in each service. Work without a marketplace connects to the service's own platform schema in `mvm_platform`, which has no business tables, so it fails instead of reaching data; there is no `no_tenant` schema. The super-admin's data is in `<svc>_console`. Code and config say so: `mvm.tenancy.database-per-marketplace`, `TenantRoutingDataSource`, `MarketplaceDatabases`; the old-layout migration script and docs are removed. |
| D2 | **One control-plane database `mvm_platform`** replaces `mvm_tenant`, `mvm_scheduler` and the 11 small per-service databases (`mvm_order`, …). |
| D3 | **Nine marketplace services, nine schemas** (section 3). device → auth, transfer → inventory, communication → notification, accounting → finance, coupons → promotion. |
| D4 | **Accounting is an optional module of finance** (`ACCOUNTING` entitlement), inside `finance_service`. Finance works fully without it. |
| D5 | **One database login per marketplace** (username chosen at creation, password generated and stored with ML-KEM-1024 + AES-256-GCM), owner of its own database only and shared by its services, plus **one super-admin database login (root)** with access to every marketplace database (revised 16 Dec 2026, section 6). A stolen marketplace login reaches that one marketplace, all its schemas; never another marketplace. |
| D6 | **Each marketplace's database location is data, not a rule:** a route row (server JDBC URL + database name) in tenant-service. At creation the super-admin keeps "Use this platform's database server" ticked (default: the current server) or enters another server's JDBC URL and admin login. Services ask tenant-service for the route and cache it. |
| D7 | Services talk through **IDs, internal APIs and outbox events**; no cross-schema SQL, joins or foreign keys. |
| D8 | **Every step that crosses a service is recorded, idempotent and retried until it reaches a final state** that the console shows. Nothing is fire-and-forget (section 7). |

## 2. Big picture
```
Browser ─► Next.js (server only) ─► Gateway :8088 ──► service ──► TenantRoutingDataSource ──► PostgreSQL cluster(s)
                                    │ host/slug → tenant UUID      │ per-marketplace pool,          ├─ mvm_platform (control plane, §4)
                                    │ strips X-Tenant-Id           │ login of THIS marketplace     └─ mvm_t_<slug> × N (9 schemas each, §5)
                                    │ entitlement pre-check        │ search_path = <svc>_service
tenant-service ──commands (ledger)──► every service  /internal/v1/tenants/{id}/…   (provision, upgrade, suspend, purge)
every service ──reconcile pull every 5 min──► tenant-service  /internal/v1/tenants?since=   (catch anything missed)
events: outbox (same tx) ─► relay ─► inbox (dedupe) ─► handler;   jobs: scheduler-service claims ─► owning service
```

## 3. Services
| Service (deployable) | Schema in each `mvm_t_<slug>` | Owns | Absorbs |
|---|---|---|---|
| gateway-service | — | routing, tenant resolution, CORS, rate limits, entitlement pre-check | |
| auth-service | `auth_service` | users, roles, credentials, 2FA, sessions, refresh tokens, **devices, sign-in history, push tokens** | device-service |
| vendor-service | `vendor_service` | applications, stores, staff, payout accounts | |
| catalog-service | `catalog_service` | categories, brands, products, variants, images, commission rules, reviews, questions | |
| inventory-service | `inventory_service` | warehouses, stock, movements, reservations, **transfers between warehouses** | transfer-service |
| order-service | `order_service` | carts, checkout attempts, orders, vendor orders, history, returns, delivery | |
| promotion-service | `promotion_service` | coupons, automatic offers, redemptions (held → confirmed → released) | coupons and offers from order-service |
| payment-service | `payment_service` | attempts, providers (eSewa, Khalti, QR, bank, COD), callbacks, manual payments, refunds, merchant keys | |
| notification-service | `notification_service` | in-app notifications, email/push delivery attempts, one-time codes, campaigns | communication-service (renamed) |
| finance-service | `finance_service` | earnings, commission, vendor balances, settlements, payouts, TDS; **accounting module**: chart of accounts, journals, periods, IRD invoices, VAT/TDS books | accounting-service |
| tenant-service | (platform only) | marketplaces, routes, credentials, provisioning, plans, subscriptions, entitlements, platform audit | |
| scheduler-service | (platform only) | schedules, claims, runs | |

- Public URLs stay the same: the gateway routes `/api/v1/accounting/**` to finance-service, `/api/v1/devices/**` to
  auth-service, and so on, so the frontend does not change.
- Each absorbed service becomes a **package (module)** in its new home, with its tables moved into the new schema.
  Its event subscriptions and jobs move with it. Calls between the absorbed module and its new home become in-process.
- **Promotion is separate** because coupons must be held and released like stock (section 8.1). Only checkout needs
  them, and the same hold/confirm/release pattern is already built for inventory.

## 4. Control plane: `mvm_platform`
| Schema | Owner (login) | Tables |
|---|---|---|
| `tenant_control` | tenant-service | `tenants` (UUID, slug, status, business model), `tenant_domains`, `tenant_database_routes` (JDBC URL, db name, login, encrypted password, platform server?, version; §6), `tenant_database_servers` (other servers' admin logins, encrypted), `tenant_commands` (§7 ledger), `tenant_service_state` (per tenant × service: provisioned?, schema version, last error), `tenant_status_history` |
| `subscription` | tenant-service | `plans`, `plan_versions` (immutable), `plan_features`, `plan_quotas`, `plan_settings`, `addons`, `addon_prices`, `subscriptions`, `subscription_items`, `invoices`, `invoice_items`, `subscription_events` |
| `entitlement` | tenant-service | `feature_catalogue`, `quota_catalogue`, `setting_catalogue`, `tenant_overrides`, `entitlement_versions` (immutable snapshots), `entitlement_audit` |
| `scheduler` | scheduler-service | `job_definitions`, `tenant_job_schedules`, `job_pauses`, `job_claims`, `job_runs` |
| `platform_audit` | tenant-service | `audit_logs` (super-admin actions) |
| `auth_platform` | auth-service | super-admin accounts, their sessions, 2FA and devices (today the "platform" schema in `mvm_auth`) |
| `<svc>_platform` | each service, only if needed | that service's platform-level outbox/inbox; none have business data |

- Each schema has its own owner role and runtime login; a service sees only its own schemas.
- **There is one registry.** The per-service `tenant_schemas` tables are removed. A service asks tenant-service
  (and caches) which marketplaces exist, their status and route. It reports its schema version back with each
  command result (§7), which lands in `tenant_service_state`.
- **Platform billing** (marketplaces paying you) lives here with **platform** merchant keys. It never touches marketplace payment tables.

## 5. Marketplace database `mvm_t_<slug>`
```
mvm_t_<slug>
├─ auth_service, vendor_service, catalog_service, inventory_service, order_service,
│  promotion_service, payment_service, notification_service, finance_service
│     each: its own tables + outbox_events, outbox_deliveries, inbox_events, job_state, databasechangelog
└─ public: extensions only (pg_trgm), CREATE revoked from PUBLIC
```
- `finance_service` holds the core finance tables (earnings, commission ledger, vendor balances, settlements,
  settlement items, payouts, TDS) and, **prefixed `accounting_`**, today's accounting tables (accounts, journals,
  lines, periods, vouchers, IRD invoices, credit notes, VAT/TDS registers, audit log). The accounting tables are
  always created, so turning accounting on later needs no migration. When the feature is off they are simply unused.
- `tenant_id` is not needed in business tables: the database is the boundary.

## 6. Database logins and where each marketplace lives (revised 16 Dec 2026)
**Onboarding stays as it is**; the "Create marketplace" form gets a **Database** section:

| Field | Rule |
|---|---|
| Database server | "Use this platform's database server", ticked by default. Unticked: that server's JDBC URL and admin login, checked by connecting once before saving |
| Database name | **shown, not editable**: `mvm_t_<slug>` (`-` → `_`), updates as the slug is typed |
| Database username | **required**; lower-case letters, digits, `_`; starts with a letter; at most 63 characters; may not start with `mvm_` or `pg_`; must not exist on that server |
| Password | **not typed**: generated by tenant-service (32 random bytes), never shown in the console or logs |

| Login | How many | Rights |
|---|---|---|
| `mvm_admin` (super-admin database login, **root**) | one per database server | `CREATEDB`, `CREATEROLE`; member of every marketplace login, so it can read and change every marketplace database; tenant-service uses it to create and drop databases and logins; you use it in pgAdmin. Never used by a service at run time |
| marketplace login (the username from the form) | **one per marketplace** | **owner of its own database**: sees and changes everything in it (every service schema, creates tables through migrations). `NOSUPERUSER NOCREATEDB NOCREATEROLE`. Cannot connect to any other marketplace's database, to `mvm_platform` or to `postgres` |
| `mvm_<svc>` (today's service logins) | one per service | their own schemas in `mvm_platform` only; **no** access to marketplace databases |

- **Isolation:** `REVOKE CONNECT … FROM PUBLIC` on every database (every marketplace database, `mvm_platform`, `postgres`), and `CONNECT` granted only
  to the owner and `mvm_admin`. A test signs in as marketplace A's login and proves it cannot open B's database, `mvm_platform` or `postgres`.
  PostgreSQL limit: any login can *list* database names (`pg_database`); none can open or read another's data.
- **Services use the marketplace's login**, with `search_path` set to their own schema so code never touches another service's tables by mistake.
  Accepted trade-off (your decision): a leaked marketplace password exposes that one marketplace, all of it; never another one.

**Password protection: post-quantum, no RSA**
- **Stored** in `tenant_control.tenant_database_routes` as ML-KEM-1024 (NIST FIPS 203, built into Java 25) + AES-256-GCM: tenant-service
  encapsulates to its own ML-KEM public key, the shared secret (via HKDF-SHA-256) encrypts the password with AES-256-GCM, and the row keeps the
  encapsulation, nonce and ciphertext. Decrypting needs tenant-service's ML-KEM private key, kept like the JWT key (`secrets/`, never in the database).
- **Delivered** to each service the same way: every service instance makes its own ML-KEM-1024 key pair in memory at start-up (nothing to store
  or register) and sends the public key with `POST /internal/v1/tenants/{id}/database` (service token, scope `tenant.provisioning`, caller must
  hold marketplace data). The answer carries the password sealed to that key, so the internal network never carries it readable and only that
  instance can open it. Kept in memory only (route cache, 10 minutes). Code: `PqcBox` (shared-kernel), `TenantServiceRoutes` (shared-persistence).

**Rotating the password without interrupting services**
1. "Rotate password" on the marketplace page (`POST /api/v1/platform/tenants/{id}/database/password`): tenant-service generates a new password,
   stores it sealed with the next version and records `tenant.database-password-changed` in its outbox (one transaction), then runs `ALTER ROLE`.
2. Each service gets the event (usually within 2 s), fetches the route and gives the pool's connector the new password for **new** connections.
   Connections already open keep working (PostgreSQL does not close signed-in sessions when a password changes).
3. Safety net, in the pool itself (`RouteConnector`): a new connection refused with `28P01` fetches the route once (threads share the fetch)
   and signs in again at once, inside Hikari's connection set-up, so waiting requests are not held until the pool's timeout. This also lets the
   event be taken in when it arrives late, since taking it in needs the marketplace's database.
4. Verified: two rotations during 45 s of continuous storefront traffic, 2,904 requests, none failed (`MarketplacePasswordRotationTest` covers it in CI).

**Route row** `tenant_database_routes`: tenant id, JDBC URL, database name, login, encrypted password, `platform_server`, password version.
Other servers' admin logins (unticked option) are stored the same way in `tenant_database_servers` and used only to create and drop.

## 7. Tenant-service ↔ services: commands that cannot get lost
Today `tenant.created` is one event; if a service misses it or fails, nothing records why (audit risk 8).
**Target:** tenant-service drives every lifecycle change as **commands** recorded in `tenant_control.tenant_commands`:

| Command | Sent to | What the service does (idempotent) |
|---|---|---|
| `PROVISION` | each required service | fetch the marketplace's route, run its migrations with the marketplace login, run its initializers (e.g. auth creates the first admin), report schema version |
| `UPGRADE` | a service behind the required version | run migrations (also done by its background roll-out) |
| `STATUS_CHANGED` | all | refresh cached status (suspend/resume/overdue/terminate rules, §10) |
| `ENTITLEMENTS_CHANGED` | all | replace the cached snapshot if the version is newer |
| `ROTATE_CREDENTIALS` | one service | reopen pools with the new version |
| `EXPORT` / `PURGE` | all | data export / secure deletion after retention (super-admin, two-person approval) |

- **Delivery:** a row per (tenant, command, service): `PENDING → SENT → DONE / FAILED(attempts, error) → DEAD` after N
  attempts or 24 h. Sent with `FOR UPDATE SKIP LOCKED` claims (safe with several tenant-service instances), exponential backoff,
  and the HTTP call made outside the transaction. The service answers with a result body (`DONE` + schema version, or
  `FAILED` + reason); a lost answer is safe because commands are idempotent.
- **Safety net in the other direction:** every service **pulls** the registry every 5 minutes
  (`/internal/v1/tenants?changedSince=`). Anything it missed (a new marketplace, a status, an entitlement version) is applied
  anyway. Two paths, one source of truth.
- **The marketplace becomes ACTIVE** only when every required service reports `PROVISION DONE` at the required version **and**
  a smoke check passes (each service's `/internal/v1/tenants/{id}/health`: can connect with its own login, schema at version).
- **Failure is visible:** the console shows each service's step, attempts and last error, with **Retry** and, for `DEAD`, **Resend**.
- Business events between services (order placed, payment confirmed, …) keep the outbox → inbox path, with an envelope that adds
  `eventVersion`, `aggregateVersion` and `correlationId`. After N attempts or 24 h they become **DEAD** (alert + resend from the
  console) instead of retrying forever. An unknown or terminated marketplace is acknowledged and logged, not retried.

## 8. Workflows that must not fail half-way
### 8.1 Checkout (order-service orchestrates; state saved at every step)
```
checkout_attempts: id = client checkoutId (Idempotency-Key), step, hold refs, order id, error, next_retry_at
NEW → STOCK_HELD → COUPON_HELD → ORDER_SAVED → (COD) PLACED | (online) AWAITING_PAYMENT → PAID → PLACED
  failure or timeout at any step → COMPENSATING: release coupon hold, release stock hold (idempotent, retried by a job) → FAILED
```
- Holds are keyed by the **checkout id**, so a retry after a lost answer finds the same hold (fixes audit risk 1). Every hold has an
  expiry, **including COD** (released when the order is placed or abandoned).
- A job resumes attempts stuck in a step after a crash. The customer sees "processing" and then a result, never a duplicate order.

### 8.2 Payments, refunds, payouts
- Attempt saved before calling the provider; timeout after sending → `AMBIGUOUS` (a real status), reconciled through the provider's
  status API before any new attempt; same Idempotency-Key + same body → stored result.
- Callbacks only trigger verification; credited once (unique provider transaction).
- Refunds and **payouts** get Idempotency-Keys and the same saved-before-call pattern (fixes the payout retry risk).
- Turning a provider off stops new starts; existing attempts still reconcile and refund.

### 8.3 Finance and accounting
- Commission/earning entries unique per (order item, type); an order item can be in only one settlement; corrections are new rows.
- The accounting module posts from finance's own changes **in the same transaction** (journal unique per source), so books and finance
  cannot drift. With `ACCOUNTING` off: no postings, endpoints answer `FEATURE_NOT_IN_PLAN`, screens are hidden, history stays readable.
  **Turning it on** back-fills journals from finance records since the start of the fiscal year (idempotent job).

## 9. Connections
- Pools: lazy, one per (marketplace, service) per instance, using that marketplace's login, min-idle 0.
- **Per instance:** at most `max-pools` (50) open; least recently used ones are closed. At most `max-connections` (30) in total.
  Waits up to 5 s, then **503 `DATABASE_BUSY`**.
- Budget: `Σ services (replicas × max-connections) + platform pools + reserve ≤ max_connections`. PgBouncer (session mode) is
  mandatory beyond ~300 or more than 2 replicas per service. Metrics per instance: pools, active/idle/waiting, timeouts.

## 10. Super-admin: setting up and running a marketplace
Console (`admin.<root>` → Marketplaces), backed by tenant-service:
1. **Create:** slug, **database server** ("Use this platform's database server", ticked by default; unticked: JDBC URL + that server's admin login, checked before saving), business model (single-vendor / multi-vendor / hybrid), legal profile, **plan version**, optional **add-ons**,
   setting values within the plan's bounds, first administrator, optional custom domain. → `PROVISIONING`.
2. **Provisioning view:** steps per service (DB created, logins created, each service provisioned, smoke check) with attempts, errors,
   **Retry**. The marketplace becomes `ACTIVE` by itself.
3. **Run it:** change plan (now, or at renewal), add or remove add-ons, override a feature/quota/setting with reason and expiry, verify
   domains, view usage against quotas, view each service's schema version, rotate credentials.
4. **Lifecycle:** `ACTIVE ⇄ OVERDUE ⇄ SUSPENDED → TERMINATED → (after retention) PURGED`. Suspended/overdue **block new business**
   (orders, sign-ups, payment starts, new products/vendors) but **allow** payment verification, refunds, stock-hold release, existing order
   completion, settlements/payouts, data export and billing access. Purge needs two super-admins.
5. **Entitlements:** plan version + add-ons + overrides + dependencies + status → **immutable snapshot with a version**. Checked at the gateway
   and in each service; cached; if tenant-service is unreachable a snapshot is used for at most 10 minutes, then the service **fails closed** (fixes audit risk 9). Keeping tenant-service up is a deployment concern (F11).
6. **Plan versions:** editing a plan creates a new version for new marketplaces; existing ones move only by an explicit action (fixes audit risk 10).

## 11. Other rules (from revision 1, unchanged)
- Tenant context: set by the filter, restored in `finally`; background work sets it explicitly; a `TaskDecorator` for any executor;
  switching marketplace inside a transaction is refused (`08TEN`).
- Gateway: `X-Tenant: platform` only from the console host; forwarded headers trusted only from configured proxies.
- Migrations: formatted SQL, never edit a changeset that has run, expand/contract, history inside each schema.
- Jobs: scheduler-service is the only authority; `JobFallback` off by default; handlers idempotent and bounded.
- Backup: cluster base backup + WAL; per marketplace `pg_dump -Fc mvm_t_<slug>` + uploads + manifest (route, versions, credential *references*);
  restore script recreates logins, verifies, then switches the route.
- Reporting: each service reads only its own schema; cross-service dashboards come from read models built from events.

## 12. Order of work
| Step | What | Done when |
|---|---|---|
| 1 ✅ | **`mvm_platform` + pure database-per-marketplace (D1a)**: move tenant-service and scheduler-service schemas there; `tenant_database_routes`, `tenant_service_state`; super-admin data from each service's `platform` schema to `<svc>_platform` in `mvm_platform`; drop per-service DBs and the `no_tenant`/`platform` schemas (each service's `tenant_schemas` moves to `<svc>_platform` until step 2 replaces it with `tenant_service_state`), the old `schema-per-tenant` setting (now `database-per-marketplace`) and the old-layout script | `\l` shows only `mvm_platform` and `mvm_t_*`; no tenant ever reaches a schema routing; marketplace creation and super-admin sign-in work |
| 2 | **Command ledger + reconcile pull + provisioning view** (§7, §10.2), plus §12a F2–F6 and F11: the real error per step, failures recorded on every path, ready only after commit, the admin's password hash sent to auth-service only, the snapshot fallback bug (F6) | stop a service during creation → marketplace waits, retry finishes, console shows it; failing migration → console shows its error; tenant-service down 5 min → open marketplaces keep working (snapshot within 10 min) |
| 3 | **Marketplace databases by slug, one login per marketplace, routes with the server option** (§6, D1, D5, D6); local data wiped once | a marketplace on the platform server and one on a second server both reach ACTIVE; one marketplace's login cannot open another's database (test); services hold no access to marketplace databases through their own logins |
| 4 | **Service consolidation**: device→auth, transfer→inventory, communication→notification, accounting→finance (+ `ACCOUNTING` feature), coupons→promotion | all tests green; frontend unchanged |
| 5 | Checkout saga with stock + coupon holds (§8.1) | lost-answer and COD-expiry tests |
| 6 | Payments `AMBIGUOUS`, refund/payout idempotency (§8.2) | timeout/replay tests |
| 7 | Connection caps (§9), context/gateway hardening (§11), F8 (sweep only marketplaces with pending work), F9 (DNS check) | 503 not hang; forged headers refused; idle marketplaces open no connections |
| 8 | Events DEAD + envelope; jobs single authority; F7 (suspension allow-list) | dead-letter and duplicate-scheduler tests |
| 9 | Plan versions, add-ons, subscriptions, platform billing (§10.5–6) | downgrade keeps obligations |
| 10 | Backup/restore scripts and drill | one marketplace restored, others untouched |

Each step is its own branch and commit, with its tests from this list. **Local data is wiped at steps 1, 3 and 4.**

## 12a. Findings from the onboarding tests (16 Dec 2026)
Failures caused on the live stack (5 marketplaces). Details per function: `how-the-system-runs.html`.

| # | Finding | Evidence | Step |
|---|---|---|---|
| F1 | Onboarding recovers by itself: service down (ACTIVE 34 s after restart), `CREATE DATABASE` blocked (125 s), same slug ×3 (one created) | tested | — |
| F2 | Provisioning failures are invisible: console shows only "pending"; the real error is in a log or replaced by "temporarily unavailable" | failing migration: PROVISIONING indefinitely, no reason shown | 2 |
| F3 | A failed set-up on the event path writes nothing to `<svc>_platform.tenant_schemas`, so nothing retries or reports it | no row for the failing marketplace | 2 |
| F4 | `TenantDirectoryClient.ready` is called inside the inbox transaction, before commit | code | 2 |
| F5 | `tenant.created` carries the first admin's password hash to all 11 services | code | 2 |
| F6 | tenant-service outage: a service drops a marketplace when its 10-minute snapshot expires; transport errors skip the stale fallback (`TenantEntitlements.of` catches only `BusinessException`); unseen slugs get 503 at the gateway | admin sign-in failed 6 min into the outage | 2 (fix now), 2+ replicas in production |
| F7 | SUSPENDED refuses every user request, including the admin's sign-in and the eSewa/Khalti return (reconciliation still settles the money) | tested | 8 |
| F8 | The outbox full sweep opens a connection to every marketplace database every 30 s per service: 25 new connections per marketplace per minute when idle | measured | 7 |
| F9 | `verifyDomain` marks a domain verified without a DNS lookup | code | 7 |
| F10 | `JobFallback` is a second job authority | code | 8 |
| F11 | tenant-service availability is an operations concern, **decided 16 Dec 2026**: at least two instances behind a health check, automatic restart, and a rollback to the last working image on a failed deploy. The code keeps the 10-minute snapshot rule (§10.5) and only fixes F6's bug, so the existing fallback works the same for every kind of failure | F6 | 2 (bug), deployment |

## 13. Decisions for you
1. **Promotion as its own deployable** (recommended, as above) or as a module inside order-service with its own schema (no network hop, but then
   coupon redemption and order saving use two logins and still need the hold pattern). Either way it gets its own schema.
2. **Secrets:** encrypted in `mvm_platform` with a master key from the environment (recommended now), or an external vault (HashiCorp Vault / cloud KMS) from the start.
