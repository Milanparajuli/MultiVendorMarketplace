# Production-readiness audit (2026-12-16)

Audit of the backend against [target-architecture.md](target-architecture.md). Status: **verified** (code + test) ·
**untested** (code, no test) · **risky** (works, but fails under load, retries or abuse) · **partial** · **missing**.
Fix size S/M/L. "Phase" = the order of work in target-architecture §17. Paths are relative to the repo root;
`SP` = `shared-persistence/src/main/java/com/multivendor/marketplace/shared/persistence`, `SK` = the same for shared-kernel.

## Top risks (fix first)
| # | Risk | Evidence | Fix | Phase |
|---|---|---|---|---|
| 1 | A checkout retry after a lost inventory answer leaves a **second, never-released stock hold**; cash-on-delivery holds have no expiry | hold reference is a fresh order number, not the checkout id: `order-service/.../checkout/CheckoutService.java:136,144`; the call is outside the `try` (:144 vs :147); COD `holdUntil = null` (:141); expiry only picks `expires_at is not null`: `inventory-service/.../reservation/ReservationService.java:232-234` | M | 6 |
| 2 | **No connection budget**: 11 services × 3 per marketplace, no cap on pools or total; 100 busy marketplaces → up to 3,560 connections vs `max_connections=200` | `SP/tenant/TenantDatabases.java:48,103-106`; `infra/docker-compose.yml:36`; pools never removed (only soft-evicted, :112-117) | M | 3 |
| 3 | **Every instance migrates every marketplace at start-up**, including terminated ones, without a lock | `SP/tenant/TenantSchemas.java:78-88`; `SP/SharedPersistenceAutoConfiguration.java:179-182` | M | **2 (now)** |
| 4 | Runtime logins have `CREATE, TEMPORARY` on every marketplace DB and run their own DDL (same login for migrations and requests) | `SP/tenant/TenantDatabases.java:194`; `TenantSchemas.java:120-126` | M | 3 |
| 5 | `X-Tenant: platform` accepted from **any client** at the gateway; four services allow platform context (auth, device, scheduler, tenant) | `gateway-service/.../TenantResolutionFilter.java:82-83`; `allow-platform` in those services' `application.yaml` | S | 4 |
| 6 | Service tokens skip the `tid` and status checks, so one leaked service secret reaches every marketplace through `/internal/**` (by design; not routed by the gateway) | `SK/tenant/TenantFilter.java:89-100`; `SK/security/ApiSecurity.java:67-70` | M (scope tokens per audience/service) | 4 |
| 7 | Events retry **forever**, including 4xx, and an unknown or terminated marketplace is retried forever too; no dead-letter state | `SP/event/OutboxRelay.java:27,149,197-200`; `db/shared/tenant/V1__outbox_inbox_jobs.sql:15-24` | M | 8 |
| 8 | Provisioning has no failure state: a service that never reports ready leaves the marketplace PROVISIONING forever, with log warnings only | `tenant-service/.../tenant/TenantAdminService.java:254-270`; `TenantDatabaseProvisioner.java:51-58` | M | 7 |
| 9 | Entitlement cache **fails open**: if tenant-service is down, a suspended marketplace keeps working from its cached copy indefinitely | `SK/tenant/TenantEntitlements.java:53-56` (maxAge 10 min not enforced on fallback) | S | 4 |
| 10 | Plan edits apply to **every** marketplace on the plan immediately (no versions) | `tenant-service/.../plan/PlanService.java:91-102` | M | 9 |

## Area by area
### 1. Tenant isolation and auth (P0)
| Item | Status | Evidence |
|---|---|---|
| Client `X-Tenant-Id` stripped on `/api/**` | verified | `TenantResolutionFilter.java:70-72,147-188`; `GatewayIntegrationTest.java:152-176` |
| …but `/docs/**` routes forward it unchanged (anonymous API docs only) | risky, low | filter skips non-`/api/` paths; gateway `application.yaml:81-165` |
| `Host` decides the marketplace for verified domains; `X-Forwarded-Host` handling depends on Tomcat defaults (`forward-headers-strategy: native`, no `remoteip` trusted proxies) | risky | `TenantResolutionFilter.java:89-90`; gateway `application.yaml:8` |
| JWT signature, issuer, audience, expiry, token type | untested (no negative test) | `SK/security/PlatformJwtValidators.java:20-31`; audiences `[mvm-api, mvm-internal]` accepted for both token types |
| `tid == X-Tenant-Id` for user tokens | verified | `TenantFilter.java:71-72`; `TenancyTest.java:102-117` |
| User status and session revocation per request | missing (15-min access tokens cannot be revoked) | auth `application.yaml:63`; `AuthProperties.java:18` |
| `TenantContext` restored in `finally` | verified (no exception-path test) | `TenantFilter.java:102-108`; `SK/tenant/TenantContext.java:50-89`; `TenancyTest.java:92-100` |

### 2. Connections (P0)
| Item | Status | Evidence |
|---|---|---|
| Lazy per-marketplace pools, min-idle 0, idle 20 s | verified | `TenantDatabases.java:97-108` |
| Cap on pools / total connections per instance | missing | see top risk 2 |
| Pool exhaustion → 503 after Hikari's default 30 s (production's `connection-timeout: 10s` is Tomcat's, not Hikari's) | risky | `DataExceptionHandler.java:48-59`; `order-service/.../application-production.yaml:9-12` |
| Pool metrics for marketplace pools | missing (built by hand, never registered) | `TenantDatabases.java:97-108` |
| `search_path` per connection → PgBouncer **session** mode only | verified | `TenantSchemaDataSource.java:117-120` |

### 3. Tenant context in background work (P0)
| Item | Status | Evidence |
|---|---|---|
| Every scheduled/virtual-thread worker sets the marketplace explicitly (`TenantContext.run/call`) | verified by trace | scheduler `run/Dispatcher.java:176`, `PausePusher.java:55`; communication `dispatch/Dispatcher.java`; `OutboxRelay.java:88-89`; `InboundEventController.java:40`; `TenantCatchUp.java:84` |
| `@Async`, `CompletableFuture`, `TaskDecorator` | none used. A new executor loses the context and **fails closed** (`requireTenantId`) | grep of `*/src/main/java` |
| Switching marketplace inside a transaction refused (`08TEN`) | untested | `TenantSchemaDataSource.java:91-100` |

### 4. Database privileges (P0)
| Item | Status | Evidence |
|---|---|---|
| Each service login owns only its own platform DB; `PUBLIC` revoked; `CREATE` on `public` revoked | untested | `infra/postgres/init/01-create-service-databases.sh:14-43` |
| Marketplace DB created by `mvm_tenant` (CREATEDB only); `PUBLIC` revoked; `pg_trgm` installed | untested | `TenantDatabases.java:165-209` |
| Runtime = migration login, with `CREATE, TEMPORARY` on the marketplace DB | risky | top risk 4 |
| No test checks grants (`has_schema_privilege` etc.) | missing | — |

### 5. Checkout across services (P0)
| Item | Status | Evidence |
|---|---|---|
| Stock hold: row locks, all or nothing, last-unit race | **verified** | `inventory/stock/StockLedger.java:45-52`; `InventoryFlowIntegrationTest.onlyOneCustomerGetsTheLastUnit` |
| Same `checkoutId` → one order | verified | `CheckoutService.java:19`; `OrderFlowIntegrationTest.java:229-255` |
| Lost hold response / COD holds | **risky** | top risk 1 |
| Release on failure via `order.stock-released` (outbox; idempotent in inventory) | partial: only when the local transaction fails; scheduling failure only logged | `OrderEvents.java:71-73`; `CheckoutService.java:169,200-206` |
| No persistent checkout-attempt state | missing | — |

### 6. Payments and finance (P0)
| Item | Status | Evidence |
|---|---|---|
| Attempt saved before the provider call; one open attempt per order; unique (provider, reference) | verified | `payment/attempt/PaymentService.java:168-173`; tenant V1 sql:86-89 |
| Khalti timeout at start → attempt FAILED (deliberate: the payment page was never shown, so it cannot be paid) | verified, acceptable | `PaymentService.java:186-191`; `PaymentFlowIntegrationTest.java:302-319` |
| Idempotency claim deleted on any failure, so a retry is allowed | acceptable for the cases above; must not apply to a future `AMBIGUOUS` outcome | `idempotency/IdempotencyStore.java:74-77` |
| Reconciler with leases checks PENDING/ambiguous attempts through the status API; gives up after a limit (manual follow-up) | verified | `attempt/Reconciler.java:33-105`; `Settlement.java:176-178`; tests :160,:192-224 |
| Callbacks re-checked through the status API; credited once (partial unique index on PAID) | verified | `PaymentService.java:263-300`; `PaymentFlowIntegrationTest.java:252` |
| Refunds: two people, cap checked at approval; no provider refund API (manual) | partial: open requests can exceed the cap until approval | `refund/RefundService.java:73-113` |
| Earnings, returns, settlements idempotent (SQL state guards, PKs, one draft settlement, statement row lock) | verified | `finance/earning/Earnings.java:53-92`; `settlement/Settlements.java:63-125`; `FinanceFlowIntegrationTest.java:100,109,212` |
| Payout: no Idempotency-Key; a retry with a new reference can record a second payout up to the balance | risky | `finance/web/AdminFinanceController.java:110-114`; `Settlements.java:284-326` |
| `ACCOUNTING` entitlement | **missing**: accounting always receives and books events | `SK/tenant/Feature.java:10-27`; tenant `application.yaml:70-74` |

### 7. Provisioning (P1)
Config-driven required services (`tenant-service/.../application.yaml:62-66`), but three lists (services, database
logins, event subscribers) must be kept in step by hand. Duplicate `tenant.created` is safe (inbox + idempotent
prepare + `FirstAdminInitializer` check). No step ledger, no FAILED state (top risk 8). The provisioning job runs on every
tenant-service instance without a lock, but it is idempotent. Evidence: `TenantAdminService.java:85-137,254-270`;
`TenantDatabaseProvisioner.java:47-68`; `TenantFlowIntegrationTest.java:58-93`.

### 8. Migrations (P1): fixed by phase 2
Flyway at every start for every row of `tenant_schemas` (terminated included), no cross-instance lock, separate
history table for shared tables. Replaced by Liquibase + `SchemaMigrator` (advisory lock, recorded version, background
roll-out, migration on first use). See target-architecture §6.

### 9. Events (P1)
| Item | Status | Evidence |
|---|---|---|
| Outbox in the same transaction; relay with `SKIP LOCKED` lease; no connection held during HTTP | verified | `OutboxPublisher.java`; `OutboxRelay.java:108-132` |
| Inbox dedupe in the handler's transaction | verified | `InboundEventService.java:62-88`; `DeviceFlowIntegrationTest.java:80` |
| Sender authenticated (`events.deliver` scope, source = token subject) | verified | `InboundEventController.java:27-31`; `InventoryFlowIntegrationTest.java:258` |
| Envelope lacks `eventVersion`, `aggregateVersion`, `correlationId` (header only) | partial | `SK/event/EventEnvelope.java:23-30` |
| Ordering: per-handler `occurredAt` guards only (catalog, payments sequence) | partial | `catalog/.../VendorUpdatedHandler.java:43`; `OrderWorkflow.java:131` |
| Retries forever; no DEAD; 4xx retried | risky | top risk 7 |
| Purges hourly (inbox 30 d, outbox 7 d), unbatched, on every instance | untested | `InboundEventService.java:43-59`; `OutboxRelay.java:171-195` |

### 10. Jobs (P1)
scheduler-service claims with `SKIP LOCKED` + lease (`Dispatcher.java:117-143`) and is the main authority.
`JobFallback` is **on by default** (`mvm.jobs.fallback-enabled`, matchIfMissing=true, `SharedPersistenceAutoConfiguration.java:242`).
The `job_state` lease prevents concurrent runs, but while scheduler-service is down a fallback job re-runs about every minute
(`JobExecutor.java:115` keeps the stale `next_expected_at`). Result envelope SUCCEEDED/SKIPPED/FAILED always over HTTP 200,
which is acceptable (`InternalJobController.java:58-62`). Full outbox sweeps and purges run on every instance without coordination.
**Untested:** relay backoff, purges, fallback, catch-up (shared-persistence has no tests).

### 11. Backup, restore and files (P1)
**Missing:** no backup or restore script or runbook (only ad-hoc notes in `docs/architecture/multi-tenancy.md:147`). Uploads
(payment QR images) live on a local volume `uploads/qr-codes/<tenant>/…` (`payment/upload/FileStore.java`, compose `:186-188`),
served publicly by id for active codes (`web/QrImageController.java:27-29`, which is acceptable for QR codes shown to buyers) and
not included in any backup. Proofs and product images are external URLs; an empty host allow-list accepts any HTTPS host
(`catalog/.../ProductService.java:336-344`).

### 12. Registries, entitlements, reporting (P2)
- DB name derived from the UUID (no route table): `TenantDatabases.java:74-80`. Works; a route table is needed only to move a marketplace to another cluster.
- `tenant_schemas` is each service's local list, reconciled by `TenantCatchUp` every 15 min. Terminated marketplaces are never removed (kept on purpose for retention).
- Suspension: user requests refused (`TenantFilter.java:111-118`); several jobs still run while SUSPENDED (reconcile, hold expiry, deadlines), which is correct; events keep flowing for every status.
- Reports query only their own service's tables: **verified** (`order/report/OrderReports.java`, inventory and accounting reports).

## Test coverage gaps
No tests for: wrong issuer/audience, database grants, `X-Forwarded-Host`, pool exhaustion, `08TEN`, relay backoff and
purges, `JobFallback`, `TenantCatchUp`, migrations, lost inventory response, payout retry. The target-architecture §16 list covers them phase by phase.
