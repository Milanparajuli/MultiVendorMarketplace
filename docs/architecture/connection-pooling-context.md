# Connection pooling: current state, risk and proposed fix (context for review)

Status 17 Dec 2026, branch `develop` (= `main` + marketplace logins). Everything under "Today" can be checked
in the code and the running stack; "Proposed" is not built yet. Visual version: the "Connections under load" page.

## Today

**Layout.** PostgreSQL 17, one cluster. `mvm_platform` (control plane: one schema per service) plus one database per
marketplace, `mvm_t_<slug>`, owned by that marketplace's own login (one login per marketplace, shared by all
services; root login `mvm_admin` creates them). Inside a marketplace database each service has its own schema.
A PostgreSQL connection belongs to one database and one login, so **no connection can be shared between two
marketplaces, at any layer.**

**Per service instance (14 services; 11 hold marketplace data):**

| Pool | Where | Size | Idle | Wait for a connection |
|---|---|---|---|---|
| Service's own pool (`mvm_platform`, own login) | `spring.datasource.hikari` in each `application.yaml` | max 10, min idle 2 (`MarketplaceDatabases.BASE_MIN_IDLE`) | Hikari default | 30 s (Hikari default, not set) |
| One pool per marketplace, opened on first use | `shared-persistence/.../tenant/MarketplaceDatabases.java` (`open`) | max `mvm.tenancy.pool-size` = 3, min idle 0 | closes idle connections after 20 s (`IDLE`) | copies the own pool's timeout: 30 s |

- Pool objects per marketplace are kept in a map and **never removed** (only idle connections close). No limit on
  the number of pools or on the total connections across them.
- Requests run on **virtual threads** (`spring.threads.virtual.enabled: true`): nothing limits how many requests
  ask for a connection at once.
- Every borrow runs `set search_path to <service schema>, public` (`TenantRoutingDataSource.route`); a connection used
  under another marketplace than the current one fails with SQLState `08TEN`.
- `spring.jpa.open-in-view: false` everywhere: a connection is held for the transaction, not the whole request.
- Work that visits every marketplace (outbox sweep, purges, jobs) closes its connections afterwards
  (`TenantRoutingDataSource.visiting` → `MarketplaceDatabases.release`). Migrations use direct, unpooled connections.
- Credentials: `RouteConnector` opens each physical connection with the marketplace's current route (from
  tenant-service, password sealed with ML-KEM-1024, cached 10 min in `TenantServiceRoutes`). On `28P01` (password
  changed) it fetches the route once, shared by all waiting threads, and signs in again inside Hikari's connection
  set-up. Verified: 2 rotations under load, 2,904 requests, 0 failures.

**PostgreSQL:** `max_connections=200` (`infra/docker-compose.yml`, k8s `BASE/postgres/statefulset.yaml`),
`superuser_reserved_connections=3`, `reserved_connections=0` → 197 usable. Measured: 51 client connections with
one marketplace and the stack idle. No `statement_timeout`, `idle_in_transaction_session_timeout`,
`idle_session_timeout` or `client_connection_check_interval` set. No PgBouncer.

## The risk

Connections ≈ own pools (28 idle, up to 140) + Σ over services touched × up to 3 × marketplaces busy in the last
20 s × replicas. Estimate (1 replica, a request touches ~3 services, ~2 connections each per busy marketplace):
10 busy → ~88, 20 → ~148, 50 → ~328 (> 197).

When the slots are full, PostgreSQL refuses new connections immediately (`53300 too many clients`). The hang is ours:
Hikari retries in the background and the request waits up to 30 s; virtual threads keep accepting requests; own
pools that need to grow are refused too, so super-admin sign-in, outbox relay, scheduler and onboarding stall.
Every marketplace is affected, and one busy marketplace can cause it alone.

Second case: a connection that is busy but will never be answered (a stuck or slow query, a transaction left open
while calling another service, a caller that has gone away). Nothing frees it today except the query finishing.

## Proposed fix (not built)

1. **Service** (`MarketplaceDatabases`): a budget per instance (20 connections across marketplaces, ≤ 3 per
   marketplace); a request waits ≤ 2 s, then 503 with `Retry-After`. When the budget is full, close idle connections
   of the least recently used marketplace (Hikari `softEvictConnections`) so the waiting one can open its own. Close
   whole pools unused for a few minutes; at most 50 pools per instance. Marketplace pools: `connectionTimeout` 2 s,
   `maxLifetime` 10 min, `leakDetectionThreshold` 10 s; JDBC `socketTimeout`, `tcpKeepAlive`.
2. **Gateway:** at most 50 requests in flight per marketplace, 429 beyond.
3. **PostgreSQL:** `reserved_connections` 20 + `pg_use_reserved_connections` granted to the services' platform logins
   and `mvm_admin`; per marketplace login set at onboarding by tenant-service (`ALTER ROLE ... CONNECTION LIMIT 5`,
   `SET statement_timeout`, `SET idle_in_transaction_session_timeout`); server-wide `client_connection_check_interval`
   and `idle_session_timeout`.
4. **PgBouncer, transaction mode** (after a spike): one pool per marketplace database+login, shared by all services
   and replicas (`max_db_connections` 3, total 120, `query_wait_timeout` 5 s). Must be proven:
   `track_extra_parameters = search_path` (PgBouncer 1.20+) or `SET LOCAL search_path` per transaction; prepared
   statements (`max_prepared_statements`, 1.21+, or `prepareThreshold=0`); `auth_query` so new and rotated
   passwords need no PgBouncer change; migrations (session advisory locks) bypass PgBouncer.
5. **Load test** with 50 marketplaces, 100 → 500 concurrent, then one hot marketplace. Pass: connections never above
   the budget; no 30 s waits; overload is a fast 429/503 in the hot marketplace only; quiet ones within 20% of normal;
   platform sign-in, events and jobs keep working; repeat during a password rotation.

Further options: cache storefront reads (invalidated by existing events); a read replica for read-only storefront
queries; spread marketplaces over several clusters (route is data: `tenant_database_routes.server_url`); size
`max_connections` from RAM; audit HTTP calls made inside transactions (e.g. checkout → inventory).

## Where to look

- `shared-persistence/src/main/java/com/multivendor/marketplace/shared/persistence/tenant/`: `MarketplaceDatabases`,
  `RouteConnector`, `TenantRoutingDataSource`, `TenantServiceRoutes`, `MarketplaceRegistry`
- `shared-persistence/.../SharedPersistenceAutoConfiguration.java` (`DatabasePerMarketplaceConfiguration`)
- `<service>/src/main/resources/application.yaml` (`spring.datasource.hikari`, `spring.threads.virtual`)
- `infra/docker-compose.yml`, `infra/postgres/init/01-create-platform-database.sh`
- Tests: `MarketplacePasswordRotationTest` (shared-persistence), `MarketplaceDatabaseIntegrationTest` (tenant-service)
- Check live: `select usename, datname, state, count(*) from pg_stat_activity where backend_type = 'client backend' group by 1,2,3;`
