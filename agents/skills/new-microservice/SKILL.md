---
name: new-microservice
description: Build a new backend microservice (order, payment, finance, accounting, media, notification, or any other) at the root of this repository, or add endpoints, events, internal calls or tables to an existing one, so it follows the platform architecture exactly. Use whenever work creates or changes a Java service in this repository, even for a "quick" endpoint.
---

# Building a microservice on this platform

The backend in this repository is a set of standalone Spring Boot 4.2 / Java 25 services sharing three libraries,
`shared-kernel`, `shared-persistence` and `shared-test` (installed in that order by `scripts/install-shared.sh`). Each service has its own `pom.xml`, Maven wrapper, Dockerfile, PostgreSQL database and
port. A new service must be indistinguishable in structure from the existing ones: the frontend, the
gateway, Swagger and the other services all rely on these conventions.

**Priority when rules conflict:** security > reliability > maintainability > readability > performance >
accessibility. **Prevent, don't repair:** make wrong states impossible with constraints, types and checks,
not with clean-up later. Make the smallest correct change.

## Workflow

1. **Design first.** Before writing code, decide and write down (in your reply to the user):
   - what the service owns (its tables). Nothing else writes them, and it reads no other service's database.
   - its public endpoints (`/api/v1/...`), who may call each one (anonymous, signed-in user, role, vendor
     member with a permission), and its internal endpoints (`/internal/v1/...`) with their scopes.
   - the events it publishes and consumes, and the synchronous internal calls it makes. Prefer events; call
     another service synchronously only when the answer is needed before replying.
   - its error codes.
   `docs/working.txt` is the product specification; check the relevant section.
2. **Scaffold.** Pick the next free port (see the services table in `README.md`), then from the repo root:
   ```bash
   agents/skills/new-microservice/scripts/new-service.sh <name> <port> "<one-line description>"
   ```
   It creates `<name>-service` with the pom, Dockerfile, profiles, security, an empty error-code enum,
   Swagger configuration, schema-per-marketplace Liquibase changelogs (`db/changelog/platform`: outbox, inbox and
   tenant_schemas in `public`; `db/changelog/tenant`: audit and quota tables in each marketplace's schema),
   tenancy settings, a MyBatis mapper, and passing tests (including the new-marketplace provisioning check). It refuses to overwrite anything. Never copy a service by hand instead.
3. **Write the domain** following `reference/conventions.md`: the schema in the **tenant** V1 migration, JPA
   entities for writes, MyBatis for reads, services, DTOs, controllers with Javadoc, events, error codes.
   Gate anything a plan may leave out with `@RequiresFeature(Feature.X)` (or `TenantEntitlements.require`),
   and count plan limits with `QuotaCounter.claim` in the same transaction as the write.
4. **Write the tests** (see "Tests" in `reference/conventions.md`): the main flows, every authorization rule,
   and the race conditions that matter.
5. **Wire it in** following `reference/wiring.md`: auth-service client registration, database, Compose,
   secrets, gateway routes, the Swagger list, and the README.
6. **Verify.** All of these must pass before you report the work done:
   ```bash
   scripts/install-shared.sh
   for s in *-service; do (cd "$s" && ./mvnw -q verify); done
   scripts/generate-dev-secrets.sh          # adds the new keys to .env, never changes existing ones
   docker compose -f infra/docker-compose.yml --env-file .env up --build -d
   ```
   Then call the new endpoints through the gateway (`http://localhost:8088`), check that
   `http://localhost:8088/docs` lists the service, and check that events reach their subscribers
   (`outbox_deliveries.delivered_at` is set). If the Postgres volume already existed, the new database must
   be created first (see `reference/wiring.md`). Report test counts and any failure as it is.
7. **Commit each feature** (the user requires this). Work on a feature branch, never directly on `main`.
   Commit each feature as soon as its tests pass: the scaffold, then each slice of domain behaviour with its
   tests, then the wiring. Each commit compiles and passes its service's tests on its own. Never commit
   `.env`, `secrets/` or `target/`. Use messages like `order-service: reserve stock when an order is placed`.

## Rules that are never broken

**Responses**
- Every response is the envelope `{status, code, message, data, errors, timestamp, traceId}`. Return
  `ApiResponse.ok(data, "Past-tense sentence.")` from controllers. Throw `BusinessException` for every
  failure. Never build an error body, never return a bare object, never catch exceptions only to rephrase them.
- Messages follow `ApiMessages`:
  - success is a short past-tense sentence ending in a period ("Order placed.").
  - validation is handled by the platform ("Please correct the highlighted fields and try again.").
  - 500/502 always becomes "Unable to proceed. Please try again or contact IT support at ...".
  - Services define only 4xx codes, in `<Name>ErrorCode`; `ErrorCodeConventionTest` enforces this.
- Lists: `PageResponse` (page numbers, max 100 rows) for back-office screens; `CursorPage` (keyset) for
  public or high-volume lists. Never `OFFSET` deep into large tables.

**Security**
- Every service validates every token itself; nothing trusts the gateway or the network.
- `/api/**` takes user tokens only and `/internal/**` service tokens only (handled by `ApiSecurity`).
- Each internal endpoint needs `@PreAuthorize("hasAuthority('SCOPE_<service>.<action>')")`, and the scope is
  granted to exactly the callers that need it in auth-service.
- Public (anonymous) endpoints are listed explicitly in `SecurityConfig` and marked `@SecurityRequirements`.
- Vendor data: check membership with `VendorAccess.require(vendorId, PERMISSION)` on every request, before
  opening a transaction. Non-members get 404 `VENDOR_NOT_FOUND`, never 403. Roles in the token are hints only.
- Customer data: always scope queries by `CurrentUser.require().id()`. Another user's row is "not found".
- Validate every input with Bean Validation (`@NotBlank`, `@Size`, `@Pattern`, `@Min`/`@Max`, `@Valid`
  on nested objects). Free text uses the `SAFE_TEXT`/`SAFE_MULTILINE` patterns; URLs must be https.
- Separation of duties: nobody approves, verifies or pays out for something they own or belong to.
- Secrets only from the environment, never defaulted, never logged, never committed. Sensitive fields are
  encrypted (`FieldEncryptor`) and masked in responses.
- Every state change writes `AuditTrail.record(...)` in the same transaction.

**Data and reliability**
- Writes: JPA entities extending `BaseEntity` (UUIDv7 id, `@Version` optimistic locking), short transactions
  on one aggregate. Reads at scale: MyBatis XML with `#{}` parameters only and indexes for every query.
- Every marketplace (tenant) has its own database `mvm_t_<slug>`, owned by that marketplace's own login, with one
  schema per service in it; requests and events run with `TenantContext` set, and the connection goes to that
  database with the marketplace's login (fetched from tenant-service, sealed with ML-KEM), in this service's schema.
  Add the new service to tenant-service's `mvm.tenant.services` and to the `tenant.database-password-changed`
  subscribers in its `application.yaml`, so it may fetch routes and hears about rotations. Domain tables never go in
  `public`. Background jobs loop with `MarketplaceRegistry.forEachTenant`. A token is valid only in its own
  marketplace (`tid` claim); the gateway sets `X-Tenant-Id`, never the client.
- The schema is owned by Liquibase (formatted SQL, `ddl-auto: none`; the tests run the changelogs). Never edit
  a changeset that has run anywhere (checksums are verified): add `<nnn+1>-<name>.sql` with a
  `--changeset mvm:<svc>-<platform|tenant>-<nnn> splitStatements:false` header and list it at the end of
  `db/changelog/platform.yaml` or `tenant.yaml`. Make changes expand/contract so old and new instances can run together. Enforce invariants with constraints (check, unique,
  foreign keys within the service, `reserved <= physical`-style checks). Money is `numeric(12,2)` and
  `BigDecimal`, never floating point.
- Never call another service inside a database transaction. Use `TransactionTemplate` after the remote
  checks, or the outbox for anything that must follow a commit.
- Cross-service state changes go through events: transactional outbox → `POST /internal/v1/events` →
  inbox de-duplication. Handlers are idempotent and ignore stale events (`occurredAt`). Declare every
  published type under `mvm.outbox.subscribers` (`[ ]` if nothing consumes it yet); publishing an undeclared
  type fails by design.
- Internal synchronous calls use HTTP interface clients (`@HttpExchange`) created by
  `InternalRestClientFactory.createClient(url, Type.class)`. **Never Feign**, never a hand-built `RestTemplate`.
  Unwrap responses with `InternalResponses.data(...)`.
- Every internal write endpoint is idempotent (a client reference, unique constraint or natural key).
- Concurrency: when two requests can race (stock, balances, counters), lock rows in a fixed order or use a
  conditional update, and write a test that races them.

**Configuration**
- `application.yaml` holds what is the same everywhere and reads every URL and secret from the environment
  with no default. The `local`, `development`, `uat` and `production` profiles hold what differs; exactly one
  must be active. Production turns API docs off.
- Configuration properties are validated `@ConfigurationProperties` records (`@Validated`).

**Documentation**
- A Javadoc sentence on every controller method states what it does, who may call it (role, permission or
  scope) and notable rules; Swagger shows it verbatim. Javadoc on DTO records explains non-obvious fields.
- Register the service's error codes in `ApiDocsConfig` (plus `VendorAccessErrorCode` if it uses
  `VendorAccess`) so every operation lists its exact error codes.

## Before you report done

- [ ] The scaffold was used; the service has no files that the others don't have a reason for.
- [ ] Every endpoint has validation, authorization, Javadoc and a test for its main rule.
- [ ] Every error code follows the convention test; there are no 5xx codes in the service.
- [ ] Every state change is audited; every cross-service effect is an event or an idempotent internal call.
- [ ] All service suites pass, the Compose stack starts, and the new endpoints work through the gateway.
- [ ] Every feature is committed on the feature branch; `git status` shows nothing left over.
- [ ] `README.md` lists the service; `.env.example` and the secrets script hold its secrets.
- [ ] Anything not built (a provider, a later integration) is stated plainly in the reply and the README's
      "Not built yet" section.
