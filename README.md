# Himal Bazaar — backend

Microservice backend for the multi-vendor marketplace described in `docs/working.txt`.
Java 25, Spring Boot 4.2, Spring Cloud 2026.0, PostgreSQL 17.

## Layout

Every service is its own standalone Spring Boot project: own `pom.xml`, Maven wrapper, Dockerfile, database
and version. Nothing builds them together.

| Project            | Port | Owns                                                             | Schema in `mvm_platform` |
|--------------------|------|------------------------------------------------------------------|----------------|
| `gateway-service`   | 8088 | The only public entry point: routing, marketplace resolution (`X-Tenant` id or host → `X-Tenant-Id`), CORS, auth rate limit, Swagger UI at `/docs` | — |
| `auth-service`      | 8081 | Users, roles, sign-in, refresh tokens (per device), JWT signing, service tokens | `auth_platform`, `auth_console` |
| `vendor-service`    | 8082 | Vendor applications, review, store profiles, staff, payout accounts | `vendor_platform` |
| `catalog-service`   | 8083 | Categories, products, variants, moderation, public product search | `catalog_platform` |
| `inventory-service` | 8084 | Stock levels, movements, reservations, returns | `inventory_platform` |
| `device-service`    | 8085 | Each user's devices, sign-in history (incl. failed attempts), device sign-out, push tokens | `device_platform`, `device_console` |
| `order-service`     | 8086 | Addresses, cart, checkout (coupon split, stock hold), one order split per store, vendor accept/reject/dispatch, delivery proof, payment and acceptance deadlines | `order_platform` |
| `payment-service`   | 8087 | eSewa and Khalti: starting payments, confirming them only through the provider's status API, background reconciliation, merchant keys per marketplace (encrypted); bank transfer, QR and cash on delivery verified by a second person; refunds with two-person approval | `payment_platform` |
| `scheduler-service` | 8090 | When each marketplace's background jobs run (schedule, pause, run now, history); the jobs themselves live in the services that own the data | `scheduler` |
| `communication-service` | 8091 | Emails (SMTP; Mailpit locally), Firebase push, in-app notifications, one-time codes (password reset, email verification); listens to the other services' events | `communication_platform` |
| `transfer-service`  | 8092 | Stock transfers between a store's warehouses: draft, dispatch (units leave the source and are in transit), receipt with damaged and missing units, cancellation, status history; inventory-service moves the stock | `transfer_platform` |
| `finance-service`   | 8093 | Store earnings (pending, on hold until the return window ends and the order is paid, eligible), settlements prepared and approved by two people, statements with VAT on commission, payouts with TDS withheld, failed payouts, penalties and corrections, reconciliation with the books | `finance_platform` |
| `accounting-service` | 8094 | Double-entry books in Bikram Sambat fiscal months (Shrawan–Ashadh): automatic entries from orders, payments and settlements (agent model), vouchers approved by a second person, reversals, month and year close; IRD tax invoices and credit notes, Sales and Purchase Books, VAT return, TDS register, VAT/TDS deposits; trial balance, P&L, balance sheet, cash flow | `accounting_platform` |
| `tenant-service`    | 8089 | Marketplaces (tenants), plans, features and limits, per-marketplace overrides, status (suspend, overdue), custom domains, set-up progress | `tenant_control` |
| `shared-kernel`      | —    | **Library, not a service**: envelope, messages, errors, security, internal clients, API docs, tenancy (context, entitlements cache, feature gates) | — |
| `shared-persistence` | —    | **Library**: outbox/inbox, audit trail, database per marketplace, quotas, cursors, field encryption, background jobs | — |
| `shared-test`        | —    | **Library, test scope**: a test marketplace, its schema and a configurable plan for the services' tests | — |
| `infra/`            | —    | Local Docker Compose stack, Postgres init and Mailpit (local inbox at http://localhost:8025) | — |

Planned next, following the same template: `media-service` (uploads). Finance and accounting follow Nepal practice;
see `docs/architecture/finance-and-accounting.md`.

## Marketplaces (multi-tenancy)

One deployment runs many marketplaces (HimalBazaar is the first). **Each marketplace has its own database**
(`mvm_t_<slug>`, e.g. `mvm_t_himal`), owned by that marketplace's own database login, which can open nothing else:
no other marketplace's database, not `mvm_platform`, not `postgres`. Inside it every service has its own schema
(`order_service`, `catalog_service`, ...). Besides the marketplaces there is one control-plane database, `mvm_platform`: tenant-service's
`tenant_control` schema is the master (marketplaces, plans, onboarding), scheduler-service has `scheduler`, and every
other service has its own `<service>_platform` schema (the marketplaces it holds, platform events) and, where the
super-admin uses it, `<service>_console`. No other database exists. **How it works, step by step, and how to operate it:
[docs/architecture/multi-tenancy.md](docs/architecture/multi-tenancy.md).** Plans and payments:
`docs/architecture/tenancy-plans-payments.md`.

- **Which database a request uses**: the gateway resolves the marketplace (below) and sets `X-Tenant-Id`; the
  service checks it against the token and makes it current (`TenantContext`). Every connection the service
  borrows then comes from that marketplace's pool, to its own database, with `search_path` set to the service's
  schema there. JPA, MyBatis and JdbcClient all go through it; without a marketplace a query finds no tables.
- **Onboarding**: the super-admin picks the marketplace's database username (the database name is fixed:
  `mvm_t_` + slug) and either this platform's PostgreSQL server or another one (JDBC URL + admin login).
  tenant-service generates the password, stores it sealed with post-quantum ML-KEM-1024 + AES-256-GCM, and creates
  the login and database with the root login `mvm_admin` (CREATEDB, CREATEROLE, not a superuser; member of every
  marketplace login). Each service fetches the route, sealed to its own in-memory key, creates and migrates its
  schema there and reports ready. "Rotate password" on the marketplace page changes it with no downtime.
- **Keys**: tenant-service's ML-KEM key pair is created on first start (`TENANT_KEM_KEY_FILE`; in Docker the
  `mvm-tenant-keys` volume). Losing it means resetting every marketplace's database password: back it up.
- **Events and jobs** of a marketplace are recorded in its database (outbox, inbox and job state live with its
  data, so an event commits with the change). Work that visits every marketplace (outbox sweep, purges, job runs)
  closes its connections afterwards, so connections grow with the marketplaces in use, not with those that exist.
- **Connections are bounded at four layers**, so a busy hour in many marketplaces cannot fill PostgreSQL: the
  gateway lets 50 requests per marketplace in flight (then 429); each service instance keeps at most 20
  marketplace connections (3 per marketplace), hands idle ones to the marketplace that needs one, and answers 503
  `MARKETPLACE_BUSY` after 2 s instead of hanging; marketplace requests go through PgBouncer in transaction mode
  (at most 5 real connections per marketplace, shared by all services); PostgreSQL 18 keeps 20 slots for platform
  work and limits each marketplace login. Details and how to check: `docs/architecture/connection-pooling-context.md`.
- **No upgrade path from older layouts** (a database per service, or a schema per marketplace): wipe local data
  with `docker compose -f infra/docker-compose.yml --env-file .env down -v`.

- **Super-admin** (the bootstrap account) signs in with `X-Tenant: platform` and manages plans and
  marketplaces at `/api/v1/platform/**`. Creating a marketplace names its plan and first administrator;
  every service prepares its schema, and the marketplace becomes `ACTIVE` by itself within seconds.
  A service added to the platform later (or one that missed the event) sets up the marketplaces it lacks by
  itself, shortly after start-up and every 15 minutes (`mvm.tenancy.catch-up-every`); until then its jobs for
  them are skipped.
- **Clients** send the marketplace **id** in `X-Tenant` (or call from its verified domain). The slug is only for
  web addresses; `GET /api/v1/tenant/by-slug/{slug}` (public) gives its id. The gateway checks the id and sets `X-Tenant-Id`; anything a client puts in `X-Tenant-Id` is dropped. `GET /api/v1/tenant` returns
  the marketplace's name and status for the frontend.
- **Tokens** carry the marketplace (`tid`) and are refused in any other (403 `TENANT_MISMATCH`).
- **Plans** decide features and limits; the super-admin can override either per marketplace, optionally
  until a date. Services cache each marketplace's entitlements in memory and drop the copy when
  tenant-service announces a change, so checking a feature costs no network call.
- **Business rules** (payment and acceptance windows, delivery charge, time zone, when a payment goes to
  review) are settings per plan, overridable per marketplace by the super-admin within fixed bounds.

## Background jobs

Each service declares its own jobs (order deadlines, expiring held stock, payment reconciliation, cleanup) and
runs them one marketplace at a time at `POST /internal/v1/jobs/{key}/runs`. **scheduler-service** decides when:
each job has a default schedule, and the super-admin can give any marketplace its own (an interval or a cron in
the marketplace's time zone, never faster than the job allows), pause it (optionally until a date), pause a job
everywhere, or run it now. Endpoints: `/api/v1/platform/jobs`, `/api/v1/platform/tenants/{id}/jobs`,
`/api/v1/platform/job-runs` (history, 30 days).

- A run never fails because of what a marketplace may do: outside its plan, paused, marketplace closed, or
  already running → **SKIPPED** with the reason, and it runs again on schedule. (Customer-facing APIs still
  answer 403 `FEATURE_NOT_IN_PLAN`.)
- Each run handles a bounded batch; when work is left it runs again a second later.
- Failed or unreachable → retried sooner than the schedule (30 s, 1 min, 2 min … 1 h), flagged after 3 in a row.
- A slot missed while the scheduler was down runs once. If the scheduler stays away longer than 5 minutes past
  a run it announced, the owning service runs the job itself (respecting pauses), so deadlines are never stuck.
- Several scheduler instances share the work safely (`SKIP LOCKED` plus a lease); one run per marketplace and job.

## Profiles

Every service needs exactly one of `local`, `development`, `uat`, `production` (`test` is for the test suites);
it refuses to start with none or several. `application.yaml` holds what is the same everywhere and requires
every URL and secret from the environment; `application-<profile>.yaml` holds what differs.

| Profile | Use | Notes |
|---------|-----|-------|
| `local` | your machine and the Compose stack | localhost defaults for URLs; secrets still from `.env`; Swagger on |
| `development`, `uat` | shared servers | everything from the environment; Swagger on, "Try it out" against `API_PUBLIC_URL` |
| `production` | live | everything from the environment; Swagger and API docs **off** |

```bash
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run     # from a service directory, with .env exported
```

## API documentation (Swagger)

`http://localhost:8088/docs` lists every service's public API (`/api/**`). Descriptions come from the Javadoc on
each endpoint, so the docs say exactly what the code says. Every operation documents its success envelope with
the real `data` type, and every error status it can return with the shared error envelope and the **exact error
codes** that status can carry for that service. Internal APIs (`/internal/**`) are documented per service at
`/v3/api-docs/internal` and are not reachable through the gateway.

## Frontend integration

Everything a frontend needs is written down; nothing should need a question to the backend team:

| Document | What it answers |
|---|---|
| This section | Headers, sign-in and tokens, responses, paging, errors: the rules every call follows |
| [`docs/frontend/tenant-and-commerce-flow.md`](docs/frontend/tenant-and-commerce-flow.md) | Which call comes when: super-admin → marketplace → admin → vendor → customer |
| [`docs/frontend/api-reference.md`](docs/frontend/api-reference.md) | Every endpoint: who may call it, headers, parameters, body fields with their rules and an example, response fields, error codes |
| http://localhost:8088/docs | The same contract live in Swagger, with "Try it out" |

`api-reference.md` is generated from the running services; after changing an API, run
`scripts/generate-api-reference.py` (with the stack up) and commit the result.

### Where to send requests

All calls go to the **gateway** (`http://localhost:8088` locally), never to a service directly. JSON in, JSON
out: send `Content-Type: application/json` with a body. Browsers may call it directly from the origins in
`GATEWAY_ALLOWED_ORIGINS` (default `http://localhost:3000`); calls from the Next.js server need no CORS.

### Request headers

| Header | When | Value |
|---|---|---|
| `X-Tenant` | **Every request**, unless the site runs on the marketplace's own verified domain | The marketplace id, or `platform` for the super-admin console. A slug or unknown id: 404 `TENANT_NOT_FOUND` |
| `Authorization` | Every endpoint that is not public (see "Who" in the reference) | `Bearer <accessToken>` |
| `Content-Type` | Requests with a body | `application/json` |
| `Idempotency-Key` | **Required** on `POST /api/v1/payments`, `POST /api/v1/payments/manual`, `POST /api/v1/admin/payments/manual`, `POST /api/v1/admin/payments/refunds` | A new random UUID per user action; the **same** value when retrying that action (see below) |
| `X-Device-Id` | Recommended on login, register and refresh, and on `GET /api/v1/devices` | A random id generated once per install/browser and stored (8–64 of `A-Z a-z 0-9 . _ : -`) |
| `X-Device-Name` | Optional, with `X-Device-Id` | e.g. `Chrome on Windows` (up to 80 characters) |
| `X-Client-Platform` | Optional, with `X-Device-Id` | `web`, `android` or `ios` |
| `X-App-Version` | Optional | The app's version, e.g. `1.4.0` |
| `X-Request-Id` | Optional | Your own correlation id (8–64 of `A-Z a-z 0-9 . _ -`); otherwise the gateway makes one |

Never send `X-Tenant-Id`: the gateway replaces it with the marketplace it resolved from `X-Tenant`. Invalid device
headers are dropped, not rejected.

### Response headers

| Header | Meaning |
|---|---|
| `X-Request-Id` | Same as `traceId` in the body; show it in error dialogs |
| `Idempotent-Replayed: true` | This answer is the stored answer to an earlier request with the same `Idempotency-Key` |
| `Retry-After` | With 429: seconds to wait before trying again |

### Signing in and staying signed in

```http
POST /api/v1/auth/login            X-Tenant: <marketplace id>     { "email": "...", "password": "..." }
POST /api/v1/auth/register         X-Tenant: <marketplace id>     { "email", "phone", "fullName", "password" }
POST /api/v1/auth/refresh          X-Tenant: <marketplace id>     { "refreshToken": "..." }
POST /api/v1/auth/logout           X-Tenant: <marketplace id>     { "refreshToken": "..." }
```

* Login, register and refresh return `data`: `accessToken` (JWT, `expiresIn` seconds: 15 minutes),
  `refreshToken` (`refreshExpiresIn` seconds: 7 days), `tokenType` `Bearer`, and `user` (`id`, `email`,
  `fullName`, `roles`, …).
* **Refresh before the access token expires**, or on a 401, then retry the call once. Every refresh returns a
  **new** refresh token: store it and discard the old one. Using an old refresh token again signs that
  session out everywhere (it looks like theft). If two browser tabs refresh at once, let one do it and share
  the result.
* Keep tokens out of `localStorage` where you can: the Next.js server should hold the refresh token in an
  `HttpOnly`, `Secure`, `SameSite=Lax` cookie and the access token in memory.
* **A token works only for the marketplace it was issued in** (403 `TENANT_MISMATCH` otherwise). The same
  email at two marketplaces is two separate accounts. The super-admin signs in with `X-Tenant: platform`.
* Roles (`CUSTOMER`, `VENDOR_OWNER`, `VENDOR_STAFF`, `MODERATOR`, `FINANCE`, `ADMIN`, `SUPER_ADMIN`) are in
  `user.roles` and in the token. After something changes them (a vendor application approved, staff roles
  edited), refresh to get them in a new token. Store staff permissions (`MANAGE_PRODUCTS`, `MANAGE_ORDERS`, …)
  are not in the token: the store endpoints check them.
* Five wrong passwords lock the account for 15 minutes; the gateway also limits sign-in attempts per IP (429).

### What the marketplace allows

Load `GET /api/v1/tenant` (public, with `X-Tenant`) when the app starts and cache it for about a minute. Its
`features` (e.g. `COUPONS`, `PAYMENT_ESEWA`) and `limits` decide what to show; an endpoint whose feature is off
answers 403 `FEATURE_NOT_IN_PLAN`. Its `status` decides the whole site: `ACTIVE`; `OVERDUE` (read-only: changes
answer 403 `TENANT_READ_ONLY`); `SUSPENDED`/`TERMINATED` (403 `TENANT_SUSPENDED`); `PROVISIONING` (409
`TENANT_NOT_READY`).

### Idempotency-Key: retrying safely

For the four money endpoints above, generate a key when the user presses the button, and keep it until you
get an answer. On a timeout or network error, send **the same body with the same key**: you get the first
answer back (`Idempotent-Replayed: true`) and nothing happens twice. A new action needs a new key; the same key
with a different body is refused (422 `IDEMPOTENCY_KEY_REUSED`), and while the first request is still running
the retry gets 409 `REQUEST_IN_PROGRESS` (wait and retry). Placing an order works the same way through the
`checkoutId` field in its body.

### Data formats

| Kind | Format |
|---|---|
| Ids | UUID strings |
| Money | JSON numbers in rupees with up to 2 decimals (`2650.00`); display as you like, send back what you received |
| Times | ISO-8601 UTC (`2026-12-09T10:00:00Z`); convert to local time for display |
| Durations (settings) | ISO-8601 (`PT30M`, `PT24H`, `P3D`) |
| Enums | UPPER_SNAKE_CASE strings, as listed in the reference |
| Phone | International form, e.g. `+9779812345678` |
| Optional fields | Leave them out or send `null` |

### Lists and paging

* **Back-office lists** take `page` (from 0), `size` and often `sort` (`field,asc|desc`) and return
  `data` = `{ content, page, size, totalElements, totalPages, first, last }`.
* **High-volume lists** (products, stock history, job runs) take `cursor` and `size` and return
  `data` = `{ content, nextCursor, hasMore }`. For the next page, send `nextCursor` back as `cursor`;
  stop when `hasMore` is false. Never build a cursor yourself.

Each list's parameters and limits are in the reference.

### Handling errors

Switch on `code`, never on `message`; show `message` to the user as is (it is written for them).

| HTTP | `code` | What the frontend does |
|---|---|---|
| 400 | `VALIDATION_FAILED` | Show each `errors[].message` beside its form field `errors[].field` |
| 400 | `MALFORMED_REQUEST` | The JSON could not be read: a frontend bug |
| 401 | `UNAUTHORIZED` | Refresh the token and retry once; else go to sign-in |
| 403 | `FORBIDDEN` / `VENDOR_PERMISSION_DENIED` | The user's role or store permission does not allow it: hide the action |
| 403 | `FEATURE_NOT_IN_PLAN` | The marketplace's plan does not include it: hide the option |
| 403 | `TENANT_MISMATCH` | Signed in at another marketplace: sign in again here |
| 403 | `TENANT_SUSPENDED` / `TENANT_READ_ONLY` | Site unavailable / read-only page |
| 404 | `NOT_FOUND` or a specific `…_NOT_FOUND` | Not found, or not visible to this user |
| 409 | e.g. `CONCURRENT_MODIFICATION`, `PRICE_CHANGED`, `TENANT_NOT_READY` | State changed: reload (for `PRICE_CHANGED`, preview again) and let the user retry |
| 422 | a business code, e.g. `QUOTA_EXCEEDED` | Explain using `message`; some codes have their own screen (see the flow guide) |
| 429 | `TOO_MANY_REQUESTS` | Wait `Retry-After` seconds |
| 500/502 | `INTERNAL_ERROR` | Show `message` (it includes the support email and `traceId`) |
| 503/504 | `SERVICE_UNAVAILABLE` / `GATEWAY_TIMEOUT` | Try again in a little while |

## Run it

Everything (13 services, Postgres, Mailpit, pgAdmin and the frontend) runs in Docker. You only need Docker:
Docker Engine with the Compose plugin on Ubuntu, Docker Desktop on Windows. The frontend is picked up from the
folder next to this repository (`../multi-vendor-marketplace-fe`); without it, only the backend starts.

The start scripts create **only the platform database** (`mvm_platform`) and the **platform super-admin**; no
marketplace. Create marketplaces in the platform console.

| | Ubuntu | Windows |
|---|---|---|
| Start (first run builds the images: several minutes) | `scripts/start.sh` | double-click `scripts\start-windows.cmd`, or run it in a terminal |
| Stop, keep the data | `scripts/start.sh --stop` | `scripts\start-windows.cmd -Stop` |
| Wipe all data and start fresh | `scripts/start.sh --reset` | `scripts\start-windows.cmd -Reset` |
| Frontend somewhere else | `FRONTEND_DIR=/path/to/fe scripts/start.sh` | `scripts\start-windows.cmd -FrontendDir C:\path\to\fe` |

**Platform super-admin** (local development only; written at the top of both scripts):

| Email | Password |
|---|---|
| `admin@himalbazaar.local` | `SuperAdmin-2026` |

These go into `.env` when the scripts first create it; an existing `.env` keeps its own values, and the scripts
print the ones in use. The account is created on the first start only (while no super-admin exists): to change it
later, edit `BOOTSTRAP_ADMIN_*` in `.env` and start with `--reset` / `-Reset`.

When it is up:

| What | Where |
|---|---|
| Platform console (sign in as the super-admin) | http://admin.localhost:3000 |
| A marketplace's storefront, seller centre and admin | http://`<slug>`.localhost:3000 |
| API docs (Swagger) | http://localhost:8088/docs |
| pgAdmin (server "mvm (local)", no sign-in) | http://localhost:5050 |
| Emails sent locally (Mailpit) | http://localhost:8025 |
| Postgres for your own SQL client (user `postgres`, password `POSTGRES_PASSWORD` in `.env`) | `localhost:5433` |

`*.localhost` addresses work in Chrome, Edge and Firefox without editing the hosts file.

**Windows notes.** Clone with Git's default settings: `.gitattributes` keeps shell scripts and `mvnw` with Unix line
endings, which the Linux containers need. A checkout made before that file existed may have Windows line endings;
re-checkout once (`git rm -r --cached . && git reset --hard`, after committing your work). If the script is blocked,
run it through the `.cmd` file, which starts PowerShell with `-ExecutionPolicy Bypass` for this script only.
After moving the repository to another folder, start once with `-Reset` / `--reset`, or run the `down` command below
first, so Docker recreates the containers from the new location.
**PostgreSQL 18 (since 17 Dec 2026):** a data volume from PostgreSQL 17 cannot be opened. Start once with
`--reset` / `-Reset` (wipes local data), or dump it first with `docker compose ... exec postgres pg_dumpall -U postgres`.

### Manual start with Docker (any system)

What the scripts do, step by step:

```bash
scripts/generate-dev-secrets.sh        # once: .env with random secrets + secrets/jwt-signing.pem (needs openssl)
docker compose -f infra/docker-compose.yml -f infra/docker-compose.frontend.yml --env-file .env up --build -d
curl localhost:8088/actuator/health    # the gateway answers once the services are up
docker compose -f infra/docker-compose.yml -f infra/docker-compose.frontend.yml --env-file .env down      # stop
docker compose -f infra/docker-compose.yml -f infra/docker-compose.frontend.yml --env-file .env down -v   # stop and wipe
```

Leave out `-f infra/docker-compose.frontend.yml` to run only the backend (for example with `npm run dev` in the
frontend; stop the frontend container first, both use port 3000). On Windows without the script, create `.env`
and the key once with `scripts\start-windows.cmd`, then use the same `docker compose` commands in PowerShell. The
full guide (IDE runs, tests, environments, troubleshooting) is [docs/running-the-backend.md](docs/running-the-backend.md).

The API alone: sign in with `X-Tenant: platform`, then create a marketplace with `POST /api/v1/platform/tenants`.

**Demo data**: with the stack running, `python3 scripts/seed-demo.py .env` creates the marketplace `himal`
(open http://himal.localhost:3000): a category tree, brands, three approved stores with products, variants, photos
and stock, a coupon (`DASHAIN10`), two storefront offers and a customer with an address, all through the public
API. It prints the logins (one password for all; pass `--password` to choose it, `--slug` for another name).

`generate-dev-secrets.sh` never changes an existing value: rerun it after pulling a new service and it only adds
the missing keys. A service's login and schemas are created only when the Postgres volume is first created; after
adding a service, rerun `infra/postgres/init/01-create-platform-database.sh` inside the Postgres container; it is
idempotent (see `agents/skills/new-microservice/reference/wiring.md`).

Running a service from the IDE: start Postgres with the compose file, export the variables from `.env`, and run
with the `local` profile (it already points at `localhost:5433` and the other services' local ports).

Building and testing (tests use Testcontainers, so Docker must be running):

```bash
scripts/install-shared.sh                 # shared-kernel, shared-persistence, shared-test, in that order
for s in *-service; do (cd $s && ./mvnw verify); done
```

## The response contract

Every response of every endpoint — success, business error, validation error, 401/403/404/405/413/429,
gateway errors, a service being down — has exactly this shape. Only the values change.

```json
{
  "status": false,
  "code": "VALIDATION_FAILED",
  "message": "Please correct the highlighted fields and try again.",
  "data": null,
  "errors": [{ "field": "email", "code": "Email", "message": "must be a well-formed email address" }],
  "timestamp": "2026-12-08T11:40:00Z",
  "traceId": "3f0c9e2a-…"
}
```

* `status` — `true` on success only. `code` — `SUCCESS` or a stable error code (see each service's `*ErrorCode`
  enum and `CommonErrorCode`). `message` — safe to show to users.
* `data` — payload on success, `null` on error. Lists are `PageResponse` (page numbers, for back-office lists)
  or `CursorPage` (`content`, `nextCursor`, `hasMore`, for high-volume public lists).
* `errors` — field problems for `VALIDATION_FAILED`, otherwise `null`.
* `traceId` — also in the `X-Request-Id` header; quote it when reporting a problem.

The single exception is auth-service's `GET /.well-known/jwks.json`, a standard key document read by JWT libraries.

### Message rules (`ApiMessages`, enforced by each service's `ErrorCodeConventionTest`)

| Outcome | `message` |
|---------|-----------|
| Success | A short past-tense sentence ending in a period: "Product created.", "Device signed out." |
| Validation (400) | Always "Please correct the highlighted fields and try again."; details are in `errors`. |
| Business error (4xx) | A plain sentence saying what is wrong and, where useful, what to do. No stack traces, no SQL, no internal names. |
| Timeout (504) | "The server took too long to respond. Please try again in a few minutes." |
| Unavailable (503) | "The service is temporarily unavailable. Please try again in a few minutes." |
| Unexpected (500, 502) | Always "Unable to proceed. Please try again or contact IT support at `SUPPORT_EMAIL` with reference `traceId`." |

Error codes are UPPER_SNAKE_CASE and stable. Services never define their own 5xx codes: those come only from
`CommonErrorCode`, so a client can rely on the list above.

## Security model

* **Tokens.** auth-service signs RS256 access tokens (15 min) and publishes the public key as a JWKS. Refresh
  tokens are opaque, stored hashed, rotated on every use; replaying a used one revokes the whole session.
  Sessions end after 30 days regardless. Accounts lock for 15 min after 5 wrong passwords.
* **Every service validates every token** (signature, issuer, audience, expiry, token type). Nothing trusts
  the gateway. User tokens reach `/api/**` only; service tokens reach `/internal/**` only, and each internal
  endpoint also needs its own scope (e.g. `vendor.read`, `auth.vendor-roles`).
* **Internal endpoints are never routed by the gateway** and services publish no ports in Compose.
* **Service-to-service calls** are Spring HTTP interface clients (`@HttpExchange` interfaces, not Feign),
  created by `InternalRestClientFactory.createClient(url, Type.class)`: client-credentials token from
  auth-service, cached and refreshed, correlation id propagated, timeouts, no redirects, downstream errors
  mapped into the same envelope. Calls made for a marketplace carry its `X-Tenant-Id` automatically.
* **Events** go through a transactional outbox: written in the same transaction as the change, delivered to
  each subscriber's `POST /internal/v1/events` with retries and backoff, de-duplicated by an inbox. A service may
  only deliver events under its own name, and each event type is accepted only from the service that owns it.
  Publishing a type that `mvm.outbox.subscribers` does not declare fails immediately (declare `[ ]` for "no
  consumers yet"), so a typo cannot silently drop events.
* **Vendor data access is by membership**, checked in vendor-service's database on every request. Roles in
  the token (`VENDOR_OWNER`, `VENDOR_STAFF`) are only hints for the UI. Non-members get 404, not 403.
* **Separation of duties.** Nobody reviews, verifies or reveals data for a vendor they belong to; the
  applicant can never approve themselves; admins cannot change their own roles or status.
* **Sensitive data.** Payout account numbers are AES-256-GCM encrypted, bound to their row; responses show the
  last 4 digits; revealing the full number is an audited finance action.
* **Audit.** Each service has an append-only `audit_log` (a trigger rejects UPDATE/DELETE), written in the same
  transaction as the change. Status history tables are append-only too.
* **Secrets** come only from the environment; services refuse to start without them. Nothing secret is committed.
* Each service has its own database user that owns only its own database.

## Persistence rules

* **Writes: JPA.** Short transactions on one aggregate; `@Version` optimistic locking on every entity, so
  concurrent edits fail with `CONCURRENT_MODIFICATION` instead of overwriting each other. Schema is owned by
  Liquibase changelogs (`db/changelog/`); Hibernate does not touch it.
* **Reads at scale: MyBatis.** Listings, search and reports are hand-written SQL in `resources/mapper/*.xml`,
  returning flat records. Sort columns are chosen with a fixed `<choose>`, never spliced; `LIKE` input is
  escaped (`SqlLike`); substring search uses `pg_trgm` GIN indexes. Statement timeout 10 s.
* **Pagination.** Back-office lists: page numbers, max 100 rows. Public/high-volume lists: keyset cursors
  (`CursorPage`), constant cost at any depth, no `count(*)`.
* **Remote calls never run inside a database transaction.** A call that grants something happens before the
  change is saved (a failure leaves nothing changed); a call that revokes happens after commit (a failure leaves
  an extra role that grants no data access, and is logged). All internal write endpoints are idempotent.

## Adding a service

Use the `new-microservice` skill (`agents/skills/new-microservice/`): `SKILL.md` lists the rules and the
workflow, `scripts/new-service.sh <name> <port> "<description>"` generates a correct empty service, and
`reference/` holds the code patterns and the exact wiring snippets. In short:

1. Generate the service with the script (never copy a service by hand).
2. Depend on `shared-kernel` (and `shared-persistence` if it has a database) at a released platform version.
3. Declare a `SecurityFilterChain` through `ApiSecurity.build(http, publicRules)`.
4. Put domain errors in a `*ErrorCode` enum; throw `BusinessException`. Never build error bodies by hand.
5. Register its client id, secret and scopes in auth-service's `mvm.auth.service-clients`.
6. Add the profile files, an `ApiDocsConfig` registering its error codes, and Javadoc on every endpoint.
7. Add its database to `infra/postgres/init`, its container to `infra/docker-compose.yml`, its secrets to
   `scripts/generate-dev-secrets.sh` and `.env.example`, and its public routes and docs route to the gateway.

## Not built yet (known gaps)

* Marketplace databases are created and grants kept by tenant-service, but not removed when a marketplace is
  terminated (its data is kept); dropping one is a manual step after the retention period.
* Categories have no images yet; the storefront picks an icon from the category's name.
* Media service. Payment proofs are links for now (no upload until media-service).
* IRD CBMS (real-time invoice sync) is modelled but switched off: invoices are marked for sync, no adapter calls IRD yet.
* The Bikram Sambat calendar table covers BS 2070–2088; extend it before Shrawan 2088.
* TDS rates (1% to stores under s.95A, supplier rules) are seeded for review by the marketplace's auditor.
* A return requested but not yet received does not hold a store's settlement; it is deducted in the next statement.
* Refunds are made in the provider's merchant portal and recorded here; no provider refund API is called.
* Vendor document uploads (needs object storage such as MinIO with pre-signed uploads).
* Phone verification by SMS (email codes are done; SMS needs a provider).
* Gateway rate limiting is per instance; move counters to Redis before running more than one gateway.
* Role grants/revokes between services are still synchronous and idempotent calls; move them to events.
* Events are delivered over HTTP from each service's outbox; add a broker (e.g. Kafka) if fan-out grows.
* Signing-key rotation (JWKS currently holds one key).
