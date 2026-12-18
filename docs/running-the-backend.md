# Running the backend

How to run, test and deploy the backend. What each service does is in the [README](../README.md); how to use the
app once it runs is in the frontend's `docs/user-guide.md`.

- [What you need](#what-you-need)
- [1. Run everything with Docker (recommended)](#1-run-everything-with-docker-recommended)
- [2. The first sign-in and the first marketplace](#2-the-first-sign-in-and-the-first-marketplace)
- [3. Day-to-day commands](#3-day-to-day-commands)
- [4. Run services from your IDE or Maven](#4-run-services-from-your-ide-or-maven)
- [5. Build and test](#5-build-and-test)
- [6. Development, UAT and production](#6-development-uat-and-production)
- [7. Troubleshooting](#7-troubleshooting)

## What you need

| Tool | Version | For |
|---|---|---|
| Docker with Compose v2 | recent | the local stack and the tests (Testcontainers) |
| JDK | **25** | building and running services outside Docker (each service has its Maven wrapper, `./mvnw`) |
| `openssl`, `bash` | any | `scripts/generate-dev-secrets.sh` |
| Node.js | 20+ | only for the frontend |

If your system Java is older, point Maven at a JDK 25 for the session:

```bash
export JAVA_HOME=~/.jdks/openjdk-25.0.2 PATH=~/.jdks/openjdk-25.0.2/bin:$PATH   # adjust to where yours is
java -version
```

## 1. Run everything with Docker (recommended)

Shortest way: `scripts/start.sh` (Ubuntu) or `scripts\start-windows.cmd` (Windows) builds and starts the backend and
the frontend and prints the super-admin sign-in; see the README's "Run it". The steps below are what they do.

From the repository root:

```bash
scripts/generate-dev-secrets.sh                                       # once: .env with random secrets + secrets/jwt-signing.pem
docker compose -f infra/docker-compose.yml --env-file .env up --build -d
curl localhost:8088/actuator/health                                   # {"status":"UP",...} once everything is up
```

The first build takes several minutes (one image per service). What is then reachable from your machine:

| Address | What |
|---|---|
| `http://localhost:8088` | The gateway: the only API entry point (`/api/v1/...`) |
| `http://localhost:8088/docs` | Swagger UI for every service's public API |
| `http://localhost:8025` | Mailpit: every email the platform sends (codes, invitations, notifications) |
| `http://localhost:5050` | pgAdmin, with this Postgres already registered as *mvm (local)* (no sign-in; localhost only) |
| `localhost:5433` | PostgreSQL (user `postgres`, password `POSTGRES_PASSWORD` in `.env`); one database per service, `mvm_<service>` |

The services themselves (ports 8081-8094) are only reachable inside the Compose network, through the gateway.
All services run with the `local` profile.

Then start the frontend (see its README): `npm install && npm run dev`, and open `http://admin.localhost:3000`.

## 2. The first sign-in and the first marketplace

`.env` holds the platform administrator: `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD`. It is created only
while no platform administrator exists.

**With the frontend**: open `http://admin.localhost:3000`, sign in with those credentials, then *Marketplaces →
New*. Give it an address such as `himalbazaar`, a plan, its details and its first administrator. When set-up shows
every service ready, open `http://himalbazaar.localhost:3000`.

**With the API only**:

```bash
TOKEN=$(curl -s localhost:8088/api/v1/auth/login -H 'X-Tenant: platform' -H 'Content-Type: application/json' \
  -d "{\"email\":\"$BOOTSTRAP_ADMIN_EMAIL\",\"password\":\"$BOOTSTRAP_ADMIN_PASSWORD\"}" | jq -r .data.accessToken)
curl -s localhost:8088/api/v1/platform/plans -H 'X-Tenant: platform' -H "Authorization: Bearer $TOKEN" | jq '.data'
# then POST /api/v1/platform/tenants with slug, planCode, profile and admin (see docs/frontend/api-reference.md)
```

Every marketplace request carries `X-Tenant: <marketplace id>` (the frontend looks the id up from the slug in the
address: `GET /api/v1/tenant/by-slug/<slug>`). Once you have signed
in, remove `BOOTSTRAP_ADMIN_*` from `.env`.

## 3. Day-to-day commands

All from the repository root; `dc` below stands for `docker compose -f infra/docker-compose.yml --env-file .env`.

| Task | Command |
|---|---|
| Status of every container | `dc ps` |
| Follow one service's log | `dc logs -f vendor-service` |
| Rebuild and restart after changing one service | `dc up --build -d vendor-service` |
| Restart without rebuilding | `dc restart vendor-service` |
| Stop everything (data kept) | `dc down` |
| Stop and **wipe all data** | `dc down -v` |
| Open a SQL prompt | `dc exec postgres psql -U postgres -d mvm_vendor` |

Database changes are Liquibase changelogs (formatted SQL) in each service's `db/changelog/`. `platform.yaml` (the
service's own database) runs when the service starts. `tenant.yaml` (the service's schema in each marketplace's
database `mvm_t_<id>`) runs when a marketplace is created, and after an upgrade in the background
(`mvm.migrations.*`) or on the marketplace's first use, whichever comes first. Each service's `public.tenant_schemas`
shows how far every marketplace is migrated (`changesets`, `changelog_version`, `status`, `error`).

**After pulling a new service** (e.g. `finance-service` and `accounting-service`):

```bash
scripts/generate-dev-secrets.sh            # adds only the missing keys; never changes existing ones
dc up -d postgres
dc exec postgres bash /docker-entrypoint-initdb.d/01-create-platform-database.sh   # creates missing logins and schemas; safe to rerun
dc up --build -d
```

## 4. Run services from your IDE or Maven

Useful for debugging. Run PostgreSQL and Mailpit in Docker, and the services you need on your machine with the
`local` profile, which points at `localhost:5433` and the other services' local ports (8081-8094).

```bash
scripts/install-shared.sh                                   # once, and after changing shared-*: installs the libraries
docker compose -f infra/docker-compose.yml --env-file .env up -d postgres mailpit
set -a; source .env; set +a                                 # every secret comes from the environment
export JWT_PRIVATE_KEY_PATH=$PWD/secrets/jwt-signing.pem    # the key on your machine, not the container path
cd auth-service && SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

- Start order: `auth-service` and `tenant-service` first (everyone else needs them), then the services you are
  working on, `gateway-service` last.
- In an IDE: run the service's `*Application` class with the active profile `local` and the `.env` variables (e.g.
  an EnvFile plugin), plus `JWT_PRIVATE_KEY_PATH` as above.
- A service started on your machine cannot be reached by the services still running in Docker (they use container
  names). Either run the whole chain locally, or stop the containers you replace and run their callers locally too.
- Mailpit's SMTP port is not published, so `communication-service` run outside Docker cannot send mail unless you
  add `"127.0.0.1:1025:1025"` to Mailpit's ports in the compose file.

## 5. Build and test

```bash
scripts/install-shared.sh                                   # shared-kernel, shared-persistence, shared-test
for s in *-service; do (cd $s && ./mvnw -B verify) || break; done    # every service
cd vendor-service && ./mvnw verify                          # one service
cd vendor-service && ./mvnw verify -Dtest=VendorFlowIntegrationTest  # one test class
```

- Tests start their own PostgreSQL with Testcontainers: Docker must be running. They never touch your local stack.
- `./mvnw -DskipTests package` builds the jar only.
- After changing an API, regenerate the frontend's reference with the stack running:
  `python3 scripts/generate-api-reference.py` (writes `docs/frontend/api-reference.md`).

## 6. Development, UAT and production

Every service needs exactly one profile, set with `SPRING_PROFILES_ACTIVE`; it refuses to start with none or more.

| Profile | Where | Differences |
|---|---|---|
| `local` | your machine, the Compose stack | localhost defaults for URLs; Swagger on |
| `development`, `uat` | shared servers | every URL from the environment; Swagger on, "Try it out" against `API_PUBLIC_URL` |
| `production` | live | every URL from the environment; Swagger and API docs **off** |

Each service has a `Dockerfile`; build one image per service and run it with:

- **Its database**: `<SERVICE>_DB_URL` (JDBC URL of `mvm_platform`), `<SERVICE>_DB_USERNAME` (default `mvm_<service>`) and
  `<SERVICE>_DB_PASSWORD`. Every service uses `mvm_platform` (its own schemas there) plus the marketplace databases; see
  `infra/postgres/init/01-create-platform-database.sh` for the logins and schemas.
- **Other services' URLs**: `AUTH_URL`, `TENANT_URL`, `VENDOR_URL`, `CATALOG_URL`, `INVENTORY_URL`, `ORDER_URL`,
  `PAYMENT_URL`, `DEVICE_URL`, `COMMUNICATION_URL`, `SCHEDULER_URL`, `TRANSFER_URL`, `FINANCE_URL`, `ACCOUNTING_URL` (internal network addresses).
- **Secrets** (all listed in `.env.example`): each service's `<SERVICE>_SERVICE_CLIENT_SECRET` (32+ characters, all
  different), `JWT_PRIVATE_KEY_PATH` for auth-service (RSA 2048+, PKCS#8), `VENDOR_DATA_KEY`, `PAYMENT_MASTER_KEY`,
  `COMMUNICATION_CODE_SECRET`. Generate them fresh per environment; never reuse local ones. Losing
  `VENDOR_DATA_KEY` or `PAYMENT_MASTER_KEY` makes stored account numbers or merchant keys unreadable.
- **Public settings**: `GATEWAY_ALLOWED_ORIGINS` and `PAYMENT_RETURN_ORIGINS` (the frontend's origins, https),
  `APP_URL` (each marketplace's web address, with `{slug}`), `API_PUBLIC_URL`, `SUPPORT_EMAIL`, `PLATFORM_NAME`.
- **Email**: a real SMTP provider in `MAIL_*`; **push**: `FIREBASE_CREDENTIALS_FILE` (empty turns push off).

Expose only the gateway publicly (behind TLS). Keep `/internal/**` and the services' own ports on the private
network. Set `BOOTSTRAP_ADMIN_*` only for the first start, then remove it. Known limits before scaling out (more
than one gateway instance, signing-key rotation, a message broker) are listed in the README under *Not built yet*.

## 7. Troubleshooting

| Symptom | Cause and fix |
|---|---|
| A service restarts in a loop; its log says `remaining connection slots are reserved` | PostgreSQL ran out of connections. The compose file sets `max_connections=200`; if you changed it or added services, raise it (`dc up -d postgres` after editing). |
| `Missing required ... ` or a placeholder error at start-up | A variable from `.env` is missing: rerun `scripts/generate-dev-secrets.sh`, then `dc up -d`. |
| `database "mvm_<x>" does not exist` | A new service on an old volume: run the database init script (section 3). |
| Liquibase fails on start-up after a big pull (e.g. the Flyway → Liquibase switch) | Your local volume predates a layout change: `dc down -v` and start again (wipes local data). |
| `release version 25 not supported` / class version errors | Maven is using an older JDK: set `JAVA_HOME` to JDK 25. |
| Tests fail with `Could not find a valid Docker environment` | Start Docker; the tests use Testcontainers. |
| No email arrives | Look in Mailpit (`http://localhost:8025`); check `dc logs communication-service`. |
| `401` on every call | The token expired (sign in again) or `X-Tenant` names another marketplace than the one you signed in to. |
| `403 FEATURE_NOT_IN_PLAN` | The marketplace's plan lacks that feature: change it in the console. |
| Port 8088, 8025 or 5433 already in use | Stop what uses it, or change the published port in `infra/docker-compose.yml` (and `API_BASE_URL` in the frontend). |
