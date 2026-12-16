# Target architecture (approved 2026-12-16)


> On approval, this document is copied to `MultiVendorMarketplace/docs/architecture/target-architecture.md` and
> replaces the shared design document. Work then proceeds in the order of section 17.
> Each section states **Today** (read from the code) and **Target** (what changes). Items marked *(verify)* are
> confirmed or corrected by the audit (section 17, phase 1) before they are changed.

## Context
You are not satisfied with the current backend, nor with the design document you shared. That document assumed
9 services, put accounting inside finance, a single `mvm_platform` database, and one database login per
marketplace and service, and it mixed price and legal notes into engineering decisions. The other AI's review
added the real risks of one database per marketplace: connections multiplying, cross-database workflows,
provisioning and migration fan-out, tenant context leaks, event and job duplication, financial idempotency, and
restore. This design keeps what the code already does well, fixes what it gets wrong, and adds what is missing,
starting with Flyway → Liquibase. Existing local databases may be wiped.

---

## 1. Fixed decisions (not reopened)
| Decision | Why |
|---|---|
| **One PostgreSQL database per marketplace** (`mvm_t_<uuid-no-dashes>`) | Your isolation rule; already built |
| **One schema per service inside it** (`order_service`, `catalog_service`, …) | Each service owns and migrates its own tables |
| **Many marketplace databases on one shared PostgreSQL cluster**; a heavy or contractual marketplace can move to its own cluster later (the route is data, not code) | Cost grows with load, not with the number of marketplaces |
| **No cross-service foreign keys, joins or writes**; services exchange IDs, internal APIs and events | Independent deploys and migrations |
| **Services stay as they are**: gateway, auth, vendor, catalog, inventory, order, payment, finance, accounting, communication, device, transfer, tenant, scheduler | A purchasable feature is an entitlement, not a new service |
| **accounting-service stays a separate service** (your earlier decision), switched on or off per marketplace by the `ACCOUNTING` entitlement. Finance works fully without it | Avoids a big merge with no benefit now |
| **Liquibase replaces Flyway** | Your TODO; also the point where migrations become controlled (section 6) |

## 2. Big picture
```
Browser ─► Next.js (server-side calls only) ─► Gateway :8088 ─► service ─► TenantSchemaDataSource ─► PostgreSQL cluster
                                               │ resolves marketplace           │ pool for (marketplace DB)      ├─ mvm_tenant      (registry, plans, entitlements, readiness)
                                               │ strips X-Tenant-Id             │ search_path = <service schema> ├─ mvm_scheduler   (schedules, claims, runs)
                                               │ rate limit, CORS               │                                ├─ mvm_<service>   (service's platform tables: tenant_schemas, platform outbox)
                                               ▼                                                                 └─ mvm_t_<id> × N  (one per marketplace; one schema per service)
                                        X-Tenant-Id (trusted)
Events: service outbox (same transaction) ─► OutboxRelay ─HTTP POST /internal/v1/events─► subscriber inbox (dedupe) ─► handler
Jobs:   scheduler-service claims due (marketplace, job) ─► POST /internal/v1/jobs/{key}/runs on the owning service
```
No message broker: events travel over HTTP from outbox to inbox. **Kept.** It is enough at this scale, and a broker
can replace the relay later without touching business code.

## 3. Who is the source of truth
| Fact | Authority | Copies (caches only, rebuilt from the authority) |
|---|---|---|
| Marketplace identity, slug, status, domains | `mvm_tenant.tenants`, `tenant_domains` | gateway cache (short TTL) |
| Marketplace database route (DB name, cluster) | **new** `mvm_tenant.tenant_database_routes` (today: derived from the UUID) | `TenantDatabases` in each service |
| Which services must be ready, and their state | `mvm_tenant.tenant_service_readiness` + **new** `tenant_provisioning_steps` | — |
| Which marketplaces a service has set up, at which schema version | the service's `tenant_schemas` (**target:** + `changelog_version`, `status`, `error`) | it is the service's own record, but tenant-service decides *which* marketplaces should exist |
| Plans, features, limits, settings, overrides | `mvm_tenant` | entitlement cache per service (event-invalidated) |
| Business data | the owning service's schema in `mvm_t_<id>` | read models built from events |

Rule: when a service's `tenant_schemas` and tenant-service disagree, tenant-service wins. `TenantCatchUp`
(every 15 minutes) reconciles them: it sets up missing marketplaces and stops work for deleted ones.

## 4. Request lifecycle and tenant isolation
1. **Next.js** calls only from the server (`src/lib/gateway/*.server.ts`) and sends `X-Tenant: <slug>`
   (or the verified custom domain as the host).
2. **Gateway** (`TenantResolutionFilter`): drops any client `X-Tenant-Id`; resolves slug or verified host to the
   UUID; unknown → 404; sets `X-Tenant-Id`. **Target:** trust `X-Forwarded-Host` only from configured proxy
   addresses; in production, a host match is required for marketplace sites, and `X-Tenant` is accepted only from the Next.js server. *(verify)*
3. **Service** (`shared-kernel TenantFilter`): checks the JWT signature, expiry, **issuer and audience** *(verify)*, then
   `token.tid == X-Tenant-Id` (else 403 `TENANT_MISMATCH`) and the user's status; checks the marketplace status (section 11);
   sets `TenantContext`; **always clears it in `finally`**.
4. **Data access:** JPA, MyBatis and JdbcClient all use `TenantSchemaDataSource`. It borrows from the marketplace's
   pool, sets `search_path` to the service schema, and tags the connection with the marketplace. Any use under a
   different current marketplace fails (`08TEN`). No marketplace → schema `no_tenant` → no tables (fails closed). **Kept.**
5. **Async work:** `TenantContext` is a ThreadLocal. **Target:** a Spring `TaskDecorator` copies the context into
   `@Async` and executor tasks and clears it afterwards; event handlers and jobs take the marketplace from the
   envelope or claim, check it against the registry, then use `TenantContext.run(...)`. A test proves a reused thread carries nothing over.

## 5. Database logins, privileges and connections
### 5.1 Logins (simpler than the shared document, still safe)
| Login | Used by | Can do |
|---|---|---|
| `mvm_tenant_provisioner` (tenant-service) | creating a marketplace | `CREATEDB` only: create a DB, `REVOKE ALL … FROM PUBLIC`, grant CONNECT |
| `<svc>_migrator` (**new**, one per service) | Liquibase only | CONNECT on marketplace DBs; owns its service schema (creates it, runs changes) |
| `<svc>` runtime (today's login) | the running service | CONNECT; **USAGE + DML only** on its own schema; **no** `CREATE`/`TEMPORARY` on the database (today it has both, `TenantDatabases.java:194`) |
- Default privileges are set `FOR ROLE <svc>_migrator IN SCHEMA <svc>` so every new table is granted to the runtime login.
- `public` schema: `REVOKE CREATE ON SCHEMA public FROM PUBLIC`; `pg_trgm` is installed by the provisioner.
- **Not adopted:** one role per marketplace × service (thousands of roles and secrets with no secrets store). The
  remaining risk, that a stolen service password reaches every marketplace's copy of *that service's* schema, is written down in an ADR
  and reviewed if a contract requires more.
- In development and tests both logins may be the same superuser (as today); production config requires them to differ.

### 5.2 Connection budget
- Pools stay **lazy, one per marketplace DB per instance, min-idle 0**. **Target additions:**
  - **Per-instance cap on open pools** (`mvm.tenancy.max-pools`, default 50): least recently used pools are closed
    and removed (today the map never shrinks);
  - **per-instance connection cap** across all its pools (`mvm.tenancy.max-connections`, default 30). When it is
    reached, a request waits up to the acquisition timeout, then gets **503 `DATABASE_BUSY`**, never a hang;
  - metrics per instance: pools open, active/idle/pending, acquisition time, evictions, timeouts.
- **Budget formula** (in the docs, checked at deploy):
  `Σ over services (replicas × max-connections) + platform pools + admin reserve ≤ PostgreSQL max_connections`.
  Local: 13 services × 1 × 30 is too many for `max_connections=200`, so local defaults become `max-connections: 10`.
- **PgBouncer in session mode** becomes mandatory when the formula exceeds about 300 or there are more than 2 replicas per service.
  **Never transaction mode**: `search_path` is session state.

## 6. Migrations (Liquibase) and how schemas reach every marketplace
### 6.1 Layout per service
```
src/main/resources/db/changelog/
  platform.yaml                 # master for the service's own DB (public schema)
  platform/001-platform.sql …   # formatted SQL, one changeset per file
  tenant.yaml                   # master for each marketplace schema: includes shared + service changes
  tenant/001-order-service.sql …
shared-persistence: db/changelog/shared/tenant/001-outbox-inbox-jobs.sql   (outbox, inbox, job_state)
```
- Every file: `--liquibase formatted sql` + `--changeset mvm:<svc>-<nnn> splitStatements:false` (13 files contain `$$`
  function bodies). Existing `V<n>__x.sql` files are moved with `git mv` and renumbered as `<nnn>-x.sql`; the SQL is unchanged.
- Masters use `includeAll` (alphabetical; zero-padded numbers). **Rules:** never edit an applied changeset
  (checksums fail); fix forward with a new file; every change is **expand/contract** (add column → deploy code that writes both
  → backfill → later drop), so old and new instances work together during a rolling deploy.
- Change history is kept **inside the service's schema** (`order_service.databasechangelog`). With a shared `public` table the services would collide.

### 6.2 Platform DB
Spring Boot runs `platform.yaml` at start-up (`spring.liquibase.change-log`, `default-schema: public`), with the
migrator login (`spring.liquibase.user`). Small, one database per service: fine at start-up.

### 6.3 Marketplace DBs: `SchemaMigrator` (new, shared-persistence)
For one (marketplace, service):
1. Open a **direct** connection with the migrator login (not the request pool).
2. `pg_advisory_lock(hashtext('<db>/<schema>'))`: replicas and catch-up wait instead of racing. Released on
   disconnect, so a crash cannot leave it stuck. While holding it, clear any stale Liquibase lock row.
3. `create schema if not exists "<svc>"`, then Liquibase `update(tenant.yaml)` with default and Liquibase schema = `<svc>`.
4. Record the result in the service's `tenant_schemas`: `changelog_version` (last changeset id), `status`
   (`READY`/`MIGRATING`/`FAILED`), `error`, `migrated_at`.

### 6.4 When migrations run (replaces "every instance migrates every marketplace inline at start-up")
- **Start-up:** platform DB only, then the instance becomes ready. It does **not** loop over every marketplace before taking traffic.
- **Background roll-out** (`MarketplaceMigrations`, reusing `TenantCatchUp`): right after start-up and every 15
  minutes, it takes marketplaces whose `changelog_version` is behind the version in the jar, in batches
  (`mvm.migrations.batch`, 20) with limited concurrency (`mvm.migrations.parallel`, 2). The advisory lock lets the other
  replicas skip a marketplace that is already being migrated (`pg_try_advisory_lock`).
- **A request for a marketplace that is not yet at this service's version:** migrated right then, under the lock (small
  delay once). If that fails, 503 `MARKETPLACE_UPGRADING` for that marketplace only. Others are unaffected.
- **New marketplace:** `tenant.created` → migrate → report ready (section 7).
- **Failure:** that marketplace is `FAILED` with the error; it is retried with backoff and visible in the platform console
  (jobs page) and in metrics. Other marketplaces and deploys continue.

## 7. Provisioning a marketplace
State machine in tenant-service (**new** `tenant_provisioning_steps`: tenant, step, status, attempts, error, timestamps;
unique on (tenant, step)):
```
PROVISIONING:
  1 CREATE_DATABASE   (provisioner; "already exists" counts as done)
  2 GRANT_LOGINS      (runtime + migrator logins of every required service; repeatable)
  3 SAVE_ROUTE        (tenant_database_routes)
  4 ANNOUNCE          (tenant.created via outbox; delivered at least once)
  5 WAIT_READY        (each REQUIRED service reports ready at changelog version ≥ the minimum)
→ ACTIVE        when all required services are ready and a smoke check passes
→ stays PROVISIONING with a visible failed step; "Retry" in the console re-runs from the first unfinished step
```
- Steps are idempotent; one tenant-service instance works on a marketplace at a time (`FOR UPDATE SKIP LOCKED` on the row).
- **Required services** come from a list in tenant-service config (not a hard-coded 11). A service added later
  sets itself up through the background roll-out; the marketplace stays ACTIVE meanwhile, and only that service's endpoints answer 503 until it is ready.
- Services handle `tenant.created` idempotently (inbox dedupe plus the migrator being repeatable).

## 8. Events (outbox → HTTP → inbox)
**Today (kept):** the event is written in the same transaction as the change (`OutboxPublisher`); `OutboxRelay` claims
deliveries with `FOR UPDATE SKIP LOCKED` and a lease, holds no connection during the HTTP call, retries with backoff,
and purges delivered events hourly; the subscriber's inbox drops duplicates by event ID.

**Target:**
- **Envelope:** `eventId, eventType, eventVersion, tenantId, aggregateId, aggregateVersion, occurredAt, source, correlationId, payload` *(verify which fields exist)*.
- **The consumer checks:** service-to-service token valid; `tenantId` exists in the registry and this service holds it; then sets the context. Unknown or deleted marketplace → acknowledged and logged, not retried forever.
- **Ordering:** handlers that change state compare `aggregateVersion` with the stored version and ignore older events.
- **Retries:** backoff as today, but after **N attempts or 24 h** a delivery goes `DEAD` (kept, alerted, and re-sent from the console) instead of retrying forever.
- **Retention:** inbox rows kept 30 days; delivered outbox rows 7 days; both purged in batches by the jobs system.
- **Metrics:** oldest pending age, dead count, retries per subscriber.

## 9. Background jobs
**Today:** scheduler-service claims due `(marketplace, job)` rows (`SKIP LOCKED` + lease), calls the owning service, applies backoff
on failure, and runs a missed slot once. **Also** each service has `JobFallback`, which runs a job itself when the scheduler is late, so there are two authorities.

**Target:**
- **scheduler-service is the only authority.** `JobFallback` is **off by default**; it can be switched on per job only for
  deadline-critical work (order payment and acceptance deadlines, stock-hold expiry), and it must take the same claim row
  in `mvm_scheduler` through an internal API, so both cannot run the same slot.
- **Handlers are idempotent and bounded** (time and item budget per run; "more work left" → re-run in a second, as today).
- **Outcome envelope:** `SUCCEEDED | SKIPPED | FAILED` + counts; HTTP status only for transport and authorization errors.
- **Per-service work inside a service** (outbox relay, purges, catch-up) runs under a PostgreSQL advisory lock per
  marketplace, so two instances never sweep the same marketplace at once.

## 10. Checkout, payment and money
### 10.1 Checkout (order-service orchestrates; saga with saved state)
**Today:** price check → stock hold in inventory (all or nothing, over HTTP) → one local transaction (order, coupon
redemption, cart lines, `order.created`); if it fails, the hold is released, or expires on its own.

**Target (formalised):**
```
checkout_attempts (order-service): id = Idempotency-Key from the client, status, hold_id, order_id, step, error
NEW ─► HOLD_REQUESTED ─► HELD ─► ORDER_SAVED ─► (COD) CONFIRMED
                │            │          └─► (online) AWAITING_PAYMENT ─► PAID ─► CONFIRMED
                └─ timeout/unknown ─► RECONCILE: ask inventory for the hold by checkout id ─► HELD or NEW
any failure after HELD ─► RELEASE_HOLD (idempotent, retried by a job) ─► FAILED
```
- The hold request carries the checkout id as its idempotency key, so a retry after a lost response returns the same hold.
- A job resumes attempts stuck in a step after a restart.
- Payment deadline passes → order cancelled → `order.cancelled` → inventory releases the hold (already exists as jobs; *verify* end to end).

### 10.2 Payments (payment-service owns them)
- Attempt row saved **before** calling the provider, with a stable provider reference (`purchase_order_id` / `transaction_uuid`).
- Timeout or connection lost after sending → **`AMBIGUOUS`**, never "failed". The reconciliation job asks the provider's status
  API by reference before any new attempt is allowed. Same key + same body → stored result; same key + new body → 422.
- **Change:** the idempotency claim of a request that ended `AMBIGUOUS` is **kept**, not deleted. Today "a failed request keeps
  nothing" *(verify whether timeouts count as failures)*.
- Callback/return parameters only trigger verification; one credit per provider transaction ID (unique index);
  amount, merchant and reference are checked against the status API.
- Refunds: same pattern (saved before the call, `AMBIGUOUS`, reconcile), with two-person approval as today.
- Feature switched off → no new starts with that provider; existing attempts still verify, reconcile and refund.

### 10.3 Finance and accounting
- finance-service owns the financial consequences: commission, store earnings, settlements, payouts, TDS.
- **Idempotency:** a commission/earning entry is unique on `(order_item_id, entry_type)`; a reversal is unique on
  `(return_id, entry_type)`; an order item can be in only one settlement (unique `settlement_items.order_item_id` among
  non-cancelled settlements); a payout is unique per settlement attempt. Corrections are new adjustment rows, never edits. *(verify existing constraints)*
- accounting-service builds the books from the same events; when `ACCOUNTING` is off it ignores new events (acknowledges them) and its
  endpoints return `FEATURE_NOT_IN_PLAN`. Finance, payouts and settlements continue. Historical books stay readable.

## 11. Plans, entitlements, settings, suspension
- **Three separate things:** *entitlement* (may use: `ACCOUNTING`, `PAYMENT_ESEWA`, quota `MAX_PRODUCTS`), *setting* (how:
  commission %, payment window), *data* (what happened). They already sit in separate tables; kept separate in the code.
- **Plan versions (new):** `plan_versions` is immutable; a marketplace points to a version; editing a plan creates a new version, which
  applies to existing marketplaces only on an explicit "move to new version" action by the super-admin.
- Entitlements are checked at the gateway (early reject) **and** in the owning service (mandatory); cached per service,
  invalidated by event, with a maximum age. If tenant-service is down, the last good copy is used up to that age, then the service fails closed.
- Quotas: `QuotaCounter` atomic claim (kept).
- **Suspension policy:** blocks new orders, registrations, payment starts and product or vendor creation. **Allows** payment verification,
  reconciliation, refunds, hold releases, completing existing orders, data export, and billing/support access. Jobs check the policy per job type, not a blanket stop.

## 12. Files, backup and restore
- Uploads: private storage, key `tenants/<id>/…`, served only through an authorised endpoint or short-lived signed URL (*verify* current `uploads/` handling).
- **Cluster:** base backup + WAL archiving (point-in-time recovery). **Per marketplace:** `pg_dump -Fc mvm_t_<id>` +
  uploads under `tenants/<id>/` + a manifest (tenant row, route, readiness, changelog versions, settings; secret *references* only).
- **Restore procedure** (script + runbook): restore into a new database → create the logins and grants → verify row counts → run
  migrations up to the current version → smoke test → switch `tenant_database_routes` → pending outbox events resume. Practised monthly in staging.

## 13. Reporting
Dashboards read **only their own service's schema** or read models built from events (e.g. finance summary tables).
There is no reporting service that queries other services' tables. Platform-wide reports (across marketplaces) come from an
explicit platform export job writing to a separate database; never from widening a service's access.

## 14. Observability
Per service: request rate, latency p95/p99, errors; pool metrics (5.2); outbox oldest-pending and dead counts; job overdue
and failed counts; payments in `AMBIGUOUS`; marketplaces `FAILED` in migrations. Marketplace IDs are not used as metric labels
(too many values); instead a "top marketplaces" admin report.

## 15. Not doing now
A message broker; one database role per marketplace; merging accounting into finance; one `mvm_platform` database; a separate
reporting service; price and legal analysis (kept as a separate note outside this design).

## 16. Tests that prove the design (added as integration tests)
Cross-tenant token → 403 with no connection borrowed · forged `X-Tenant-Id` stripped · no tenant → no tables · pooled
connection reused after a tenant switch → `08TEN` · runtime login cannot `CREATE SCHEMA` or read another service's schema ·
two migrations of one marketplace at once → one waits · migration failure → that marketplace FAILED, others fine ·
provisioning stopped at a step → retry finishes, no duplicates · duplicate and out-of-order event → applied once, older ignored ·
two schedulers on one job → runs once · last-unit stock race → one wins · provider success + client timeout →
`AMBIGUOUS` → reconciled, no second attempt · replayed callback → credited once · commission event replayed → one
entry · suspended marketplace → payments still reconcile · restore one marketplace → others unaffected · pool cap
reached → 503, not a hang · load test with 10/25/50 active marketplaces.

## 17. Order of work (each phase a reviewed change with its tests)
| Phase | What | Main files |
|---|---|---|
| 1 | **Audit**: confirm every *(verify)* item, report with `path:line` → `docs/architecture/production-readiness-audit.md`; copy this design to `docs/architecture/target-architecture.md` | read-only (`fast-worker` scans per area, then I check every finding) |
| 2 | **Liquibase + SchemaMigrator** (section 6) | `shared-persistence/.../tenant/{TenantSchemas,SchemaMigrator,TenantCatchUp}.java`, `SharedPersistenceAutoConfiguration.java`, 13 `pom.xml`, `application*.yaml`, about 70 SQL files `git mv`, `new-microservice` skill template, docs, `TODO` |
| 3 | Logins and privileges (5.1) + connection caps (5.2) | `TenantDatabases.java`, `TenantSchemaDataSource.java`, `infra/postgres` init, compose |
| 4 | Tenant context propagation + gateway hardening (4) | `TenantContext`, `TenantFilter`, `TenantResolutionFilter` |
| 5 | Payments `AMBIGUOUS` claim + finance unique constraints (10.2–10.3) | `IdempotencyStore`, `PaymentService`, finance changelog |
| 6 | Checkout saga state (10.1) | order-service `checkout/`, inventory hold API |
| 7 | Provisioning steps (7) + registry routes (3) | tenant-service `tenant/` |
| 8 | Events: envelope, ordering, dead letters, retention (8); jobs: single authority (9) | shared-persistence `event/`, `job/`, scheduler `run/` |
| 9 | Plan versions, suspension policy (11); backup/restore scripts (12) | tenant-service `plan/`, `scripts/` |

## Verification of each phase
- `scripts/install-shared.sh`; `./mvnw -B verify` in every changed service (Testcontainers, Docker running); the new tests from section 16 for that phase.
- Local stack: `docker compose -f infra/docker-compose.yml --env-file .env down -v && … up --build -d`; health check at `:8088`;
  create a marketplace in the console → ACTIVE; frontend `npm run build && npm run lint`.
- Phase 2 specifically: `<svc>.databasechangelog` exists in each `mvm_t_<id>` schema; `grep -ri flyway` (excluding `target/`) returns nothing;
  restarting a service with 3 marketplaces does not migrate them inline (log shows the background roll-out).

