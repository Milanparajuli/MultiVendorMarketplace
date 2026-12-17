# Connection pooling: how marketplace connections are bounded (context for review)

Status 17 Dec 2026, branch `feature/connection-budget` (built on `develop`). Earlier state and the risk it removed are
at the end. Visual version: the "Connections under load" page.

## The problem it solves

One PostgreSQL database per marketplace (`mvm_t_<slug>`), one login per marketplace, one schema per service. A
PostgreSQL connection belongs to one database and one login, so **no connection can be shared between two
marketplaces, at any layer**. Before this change each of 11 services kept a pool per marketplace (up to 3 connections,
30 s wait) with no total: about 20 busy marketplaces filled PostgreSQL's 197 usable slots, then every request needing
a new connection waited 30 s, in every marketplace, and platform work (sign-in, events, jobs) stalled too.

## How it works now: four layers

```
request ─► ① gateway ─► ② service instance ─► ③ PgBouncer ─► ④ PostgreSQL 18
           50 in flight    20 connections        ≤ 5 real per      20 slots reserved for platform logins;
           per marketplace total, ≤ 3 per         marketplace,       per marketplace login: CONNECTION LIMIT,
           → 429           marketplace; 2 s wait  transaction mode   statement / idle timeouts
                           → 503 MARKETPLACE_BUSY  5 s wait → error
migrations ───────────────────────────────────────────────────────► PostgreSQL directly (session advisory lock)
own platform pools (mvm_platform) ────────────────────────────────► PostgreSQL directly (reserved slots)
```

| Layer | What | Where | Default (config key) |
|---|---|---|---|
| ① Gateway | Requests of one marketplace in flight per gateway instance; beyond: 429 `TOO_MANY_REQUESTS`, `Retry-After: 1` | `gateway-service/.../MarketplaceConcurrencyFilter.java` (after `TenantResolutionFilter`) | 50 (`mvm.gateway.max-requests-per-marketplace`, env `GATEWAY_MAX_REQUESTS_PER_MARKETPLACE`) |
| ② Service: budget | Open connections to all marketplace databases per instance. Full: close the idle connections of the least recently used other marketplace, wait up to 2 s, else 503 `MARKETPLACE_BUSY` with `Retry-After: 2` | `shared-persistence/.../tenant/ConnectionBudget.java`, `RouteConnector.java` | 20 (`mvm.tenancy.max-connections`) |
| ② Service: per marketplace | Connections per marketplace per instance; wait before 503 | `MarketplaceDatabases.open` (Hikari) | 3 (`mvm.tenancy.pool-size`), 2 s (`mvm.tenancy.connection-wait`) |
| ② Service: pools | Pools unused this long are closed; most pools kept (least recently used closed first, only when nothing is in use) | `MarketplaceDatabases.closeUnusedPools` (thread `marketplace-pools`) | 5 min (`mvm.tenancy.pool-unused-after`), 50 (`mvm.tenancy.max-pools`) |
| ② Service: dead connections | Idle closed after 20 s; replaced after 10 min; held > 60 s logged with the caller's stack; JDBC `connectTimeout` 5 s, `socketTimeout` 120 s, `tcpKeepAlive` | `MarketplaceDatabases`, `RouteConnector` | constants |
| ③ PgBouncer | Transaction mode; one pool per marketplace database + login, shared by all services and replicas: 3 real connections, 2 more after 1 s, never more than 5; clients wait ≤ 5 s; idle real connections closed after 60 s | `infra/pgbouncer/{Dockerfile,pgbouncer.ini,entrypoint.sh}`; k8s `BASE/pgbouncer/` | `default_pool_size=3`, `reserve_pool_size=2`, `max_db_connections=5`, `query_wait_timeout=5`, `server_idle_timeout=60` |
| ④ PostgreSQL | `reserved_connections=20` for logins granted `pg_use_reserved_connections` (the services' platform logins, `mvm_admin`, `pgbouncer_auth`); `client_connection_check_interval=2000` (stops queries whose client left) | `infra/docker-compose.yml` command, `infra/postgres/init/01-create-platform-database.sh`; k8s `BASE/postgres/statefulset.yaml` | `max_connections=200` |
| ④ Per marketplace login | `CONNECTION LIMIT 30`, `statement_timeout 30s`, `idle_in_transaction_session_timeout 30s`, `idle_session_timeout 15min`; set at creation and at every tenant-service start (existing marketplaces get changes) | `tenant-service/.../database/MarketplaceDatabaseService.applyLimits` | `mvm.tenant.database.{connection-limit,statement-timeout,idle-in-transaction-timeout,idle-session-timeout}` |

**Routes.** tenant-service hands each service the route (password sealed with ML-KEM-1024): `jdbcUrl` for requests is
`jdbc:postgresql://pgbouncer:6432/<db>` when `mvm.tenant.database.pooler-url` (env `MVM_DB_POOLER_URL`) is set and the
database is on this platform's server; `directJdbcUrl` always goes to PostgreSQL and is used by migrations
(`MarketplaceDatabases.direct`). Marketplaces on another server (chosen at onboarding) connect directly.
Migrations switch the statement and idle timeouts off for their own session (`SchemaMigrator.migrate`).

**PgBouncer sign-in.** `auth_query` through login `pgbouncer_auth`, which may only call `pgbouncer.get_auth(name)` in
database `postgres`. It returns the password hash of marketplace logins only: never a superuser, a login with
CREATEDB/CREATEROLE, or names starting `mvm_`, `pg_`, `pgbouncer_`. New marketplaces and password changes need no
PgBouncer change. Through PgBouncer a wrong password is SQLState `08P01` "SASL authentication failed" (not `28P01`);
`MarketplaceDatabases.passwordRefused` treats both as "fetch the new password".

## Why PostgreSQL 18 (measured, not assumed)

Each service sets its own `search_path`; in transaction mode PgBouncer hands one real connection to many services in
turn and must restore each one's `search_path`. It can only if PostgreSQL reports changes to it, which 18 does and 17
does not. Spike (two "services", one shared real connection, 1,200 queries each way):

| | PostgreSQL 17 | PostgreSQL 18 |
|---|---|---|
| `SET search_path` once per connection | **600 of 1,200 read the other service's schema** | 0 wrong |
| `currentSchema` at sign-in | **600 of 1,200 wrong** | 0 wrong |

Also verified on 18 through PgBouncer: JDBC server-side prepared statements (repeated 300 times); password rotation
(old client keeps working, new client with new password works, old password refused, a new real connection for an
old client works); root and superuser logins refused. tenant-service refuses to start with a pooler configured on a
server older than 18 (`MarketplaceDatabaseService.checkPooler`).

**Upgrade note.** PostgreSQL 18 cannot open a 17 data folder. Local: `scripts/start.sh --reset` (wipes data).
Kubernetes: dump and restore before switching an existing cluster.

## Tests

- `shared-persistence`: `MarketplaceConnectionBudgetTest` (budget 3, 3 marketplaces, PostgreSQL 18): idle connections
  of a quiet marketplace handed to a busy one in < 1 s; full budget → busy in < 4 s (wait 1 s), not 30 s; one
  marketplace capped at its share while another still gets connections; unused pools closed and reopened.
  `BusyAnswerTest`: JDBC and JPA paths answer 503 `MARKETPLACE_BUSY` + `Retry-After`; a database that is down stays
  `SERVICE_UNAVAILABLE`. `MarketplacePasswordRotationTest`.
- `gateway-service`: `MarketplaceConcurrencyFilterTest`.
- `tenant-service`: `MarketplaceDatabaseIntegrationTest` checks the login's `CONNECTION LIMIT` and timeouts.

## Check it yourself (local stack)

```sql
-- PostgreSQL (localhost:5433, user postgres): who holds connections
select usename, datname, state, count(*) from pg_stat_activity
 where backend_type = 'client backend' group by 1, 2, 3 order by 4 desc;
show reserved_connections;                                   -- 20
select rolname, rolconnlimit, rolconfig from pg_roles where rolname like '%\_owner';
```
```sh
# PgBouncer (password: PGBOUNCER_AUTH_PASSWORD in .env): pools per marketplace, waiting clients, real connections
psql -h localhost -p 6432 -U pgbouncer_auth pgbouncer -c 'show pools' -c 'show stats'
```

## Before this change (for comparison)

Per instance: a Hikari pool per marketplace (max 3, 30 s wait, never removed), no total, requests on virtual threads
with no cap, services connecting straight to PostgreSQL 17 (`max_connections=200`, nothing reserved, no timeouts).
Estimate at ~3 services and ~2 connections per busy marketplace: 20 busy → ~148, 50 → ~328 (> 197).

## Not done (options for later)

Cache storefront reads (invalidated by existing events); a read replica for read-only storefront queries; spread
marketplaces over several clusters (route is data: `tenant_database_routes.server_url`); size `max_connections` from
RAM; audit HTTP calls made inside transactions (e.g. checkout → inventory); a 50-marketplace load test in CI.
