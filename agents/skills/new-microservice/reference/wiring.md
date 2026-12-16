# Wiring a new service into the platform

The snippets use `order-service`, port 8086, env prefix `ORDER`. Replace them with the names the scaffold
printed. Follow the existing entries in each file; they show the exact indentation.

## 1. auth-service: the service's identity

`auth-service/src/main/resources/application.yaml`, under `mvm.auth.service-clients`:

```yaml
      order-service:
        secret: ${ORDER_SERVICE_CLIENT_SECRET}
        scopes: [ internal, vendor.read, inventory.reserve, events.deliver ]   # exactly what it calls
```

`auth-service/src/test/resources/application-test.yaml`, under `mvm.auth.service-clients`:

```yaml
      order-service:
        secret: test-order-service-secret-0123456789abcdef
```

Every service also needs `tenant.read` (plans and features) and `tenant.provisioning` (reports a new
marketplace ready), and tenant-service must announce marketplaces to it, in
`tenant-service/src/main/resources/application.yaml` (and the local and test yaml for the URL):

```yaml
  tenant:
    services: [ ..., order-service ]
  outbox:
    subscribers:
      tenant.created: [ ..., order-service ]
      tenant.entitlements-changed: [ ..., order-service ]
    endpoints:
      order-service: ${ORDER_URL}
```

If **other** services call the new one, add its scopes (e.g. `orders.read`) to their clients here too. If the
new service consumes events, the sender's client needs `events.deliver`, and the sender's
`mvm.outbox.endpoints` needs `order-service: ${ORDER_URL}`.

## 2. Database

`infra/postgres/init/01-create-platform-database.sh`: the login, and its schema in `mvm_platform` (add
`<name>_console` too if the super-admin uses the service). There is no database per service.

```bash
service_login mvm_order         "${ORDER_DB_PASSWORD:?ORDER_DB_PASSWORD is required}"                 order_platform
```

The script runs by itself only when the Postgres volume is first created. It is idempotent, so on an existing
volume (after adding the password to `.env` and the Compose `postgres` environment) rerun it; existing
roles and schemas are left alone:

```bash
docker compose -f infra/docker-compose.yml --env-file .env up -d postgres      # picks up the new password variable
docker compose -f infra/docker-compose.yml --env-file .env exec -T postgres bash /docker-entrypoint-initdb.d/01-create-platform-database.sh
```

## 3. Docker Compose (`infra/docker-compose.yml`)

- `x-common-env`: `ORDER_URL: http://order-service:8086`
- `postgres.environment`: `ORDER_DB_PASSWORD: ${ORDER_DB_PASSWORD:?set in .env}`
- `auth-service.environment`: `ORDER_SERVICE_CLIENT_SECRET: ${ORDER_SERVICE_CLIENT_SECRET:?set in .env}`
- a new service, with no `ports:` (only the gateway is published):

```yaml
  order-service:
    <<: *service
    build:
      context: ..
      dockerfile: order-service/Dockerfile
    depends_on:
      postgres:
        condition: service_healthy
      auth-service:
        condition: service_started
    environment:
      <<: *common-env
      ORDER_DB_URL: jdbc:postgresql://postgres:5432/mvm_platform
      ORDER_DB_PASSWORD: ${ORDER_DB_PASSWORD}
      ORDER_SERVICE_CLIENT_SECRET: ${ORDER_SERVICE_CLIENT_SECRET}
```

- `gateway-service.depends_on`: add `- order-service`.

Check it with `docker compose -f infra/docker-compose.yml --env-file .env config -q`.

## 4. Secrets

`scripts/generate-dev-secrets.sh`, next to the other `ensure` lines:

```bash
ensure ORDER_DB_PASSWORD "$(random 32)"
ensure ORDER_SERVICE_CLIENT_SECRET "$(random 48)"
```

`.env.example`: `ORDER_DB_PASSWORD=change-me` and `ORDER_SERVICE_CLIENT_SECRET=change-me-to-at-least-32-characters-long`
in their sections. Run `scripts/generate-dev-secrets.sh`; it only appends missing keys.

## 5. Gateway (`gateway-service`)

`src/main/resources/application.yaml`, under `routes`, after the other API routes. Only public paths are routed,
never `/internal/**`:

```yaml
            - id: order
              uri: ${ORDER_URL}
              predicates:
                - Path=/api/v1/orders/**,/api/v1/sales/**,/api/v1/admin/orders/**
```

after the other `-docs` routes:

```yaml
            - id: order-service-docs
              uri: ${ORDER_URL}
              predicates:
                - Path=/docs/order-service/v3/api-docs/public
                - Method=GET
              filters:
                - StripPrefix=2
```

and under `springdoc.swagger-ui.urls`:

```yaml
      - name: order-service
        url: /docs/order-service/v3/api-docs/public
```

Add `ORDER_URL: http://localhost:8086` to `src/main/resources/application-local.yaml`, and
`ORDER_URL: http://localhost:1` to `src/test/resources/application-test.yaml`. Add the docs URL to
`GatewayIntegrationTest.servesOneSwaggerUiForEveryServiceAndOnlyPublicDocuments`. If a route path could match
another service's paths, make both explicit; the first matching route wins.

## 6. Other services' local profiles

Every service that calls the new one (synchronously or with events) needs `ORDER_URL: http://localhost:8086` in
its `application-local.yaml`, and `ORDER_URL: http://localhost:1` in its `application-test.yaml`.

## 7. README (`README.md`)

Add a row to the services table (project, port, what it owns, database), and move the service out of the
"Planned next" line and the "Not built yet" list.
