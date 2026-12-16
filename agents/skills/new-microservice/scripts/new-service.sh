#!/usr/bin/env bash
# Scaffolds a new standalone microservice at the repository root, following the platform architecture:
# own pom/mvnw/Dockerfile/database, profiles, security, error codes, Swagger, audit/outbox/inbox tables, tests.
# Usage: new-service.sh <name> <port> "<one-line description>"
#   name: lower-case word(s) without the -service suffix, e.g. order, payment, notification
#   port: an unused port (8081-8085 and 8088 are taken; see the README table)
# It refuses to overwrite anything. After it runs: write the domain, then do the wiring it prints.
set -euo pipefail

if [[ $# -ne 3 ]]; then
  echo "usage: $0 <name> <port> \"<description>\"" >&2; exit 2
fi
NAME="$1"; PORT="$2"; DESC="$3"
[[ "$NAME" =~ ^[a-z][a-z0-9]*(-[a-z0-9]+)*$ ]] || { echo "name must be lower-case words joined by '-'" >&2; exit 2; }
[[ "$NAME" != *-service ]] || { echo "give the name without the -service suffix" >&2; exit 2; }
[[ "$PORT" =~ ^[0-9]{4,5}$ ]] || { echo "port must be a number" >&2; exit 2; }
[[ "$DESC" != *'"'* && "$DESC" != *'<'* && "$DESC" != *'&'* ]] || { echo "description must not contain \" < &" >&2; exit 2; }

SERVER="$(cd "$(dirname "$0")/../../../.." && pwd)"
[[ -d "$SERVER/shared-kernel" ]] || { echo "cannot find shared-kernel in $SERVER" >&2; exit 1; }
TEMPLATE="$SERVER/device-service"
SVC="$NAME-service"
DIR="$SERVER/$SVC"
[[ ! -e "$DIR" ]] || { echo "$DIR already exists" >&2; exit 1; }
if grep -rqs "_PORT:$PORT}" "$SERVER"/*-service/src/main/resources/application.yaml; then
  echo "port $PORT is already used by: $(grep -ls "_PORT:$PORT}" "$SERVER"/*-service/src/main/resources/application.yaml)" >&2; exit 1
fi

PKG="${NAME//-/}"                                                     # order-history -> orderhistory
CLS="$(sed -E 's/(^|-)([a-z])/\U\2/g' <<<"$NAME")"                     # order-history -> OrderHistory
ENV="$(tr 'a-z-' 'A-Z_' <<<"$NAME")"                                   # order-history -> ORDER_HISTORY
DB="mvm_${NAME//-/_}"                                                  # order-history -> mvm_order_history
JAVA="$DIR/src/main/java/com/multivendor/marketplace/$PKG"
TEST="$DIR/src/test/java/com/multivendor/marketplace/$PKG"
RES="$DIR/src/main/resources"

mkdir -p "$JAVA/config" "$JAVA/web/dto" "$JAVA/query" "$RES/db/changelog/platform" "$RES/db/changelog/tenant" "$RES/mapper" "$TEST" "$DIR/src/test/resources"
cp -r "$TEMPLATE/.mvn" "$TEMPLATE/mvnw" "$TEMPLATE/mvnw.cmd" "$TEMPLATE/.gitignore" "$TEMPLATE/.gitattributes" "$DIR/"
sed "s/device-service/$SVC/g" "$TEMPLATE/Dockerfile" > "$DIR/Dockerfile"
sed -e "s#<artifactId>device-service</artifactId>#<artifactId>$SVC</artifactId>#" \
    -e "s#<name>device-service</name>#<name>$SVC</name>#" \
    -e "s#<description>.*</description>#<description>$DESC</description>#" "$TEMPLATE/pom.xml" > "$DIR/pom.xml"

# ---- Java -------------------------------------------------------------------------------------------
cat > "$JAVA/${CLS}ServiceApplication.java" <<EOF
package com.multivendor.marketplace.$PKG;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ${CLS}ServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(${CLS}ServiceApplication.class, args);
    }
}
EOF

cat > "$JAVA/${CLS}ErrorCode.java" <<EOF
package com.multivendor.marketplace.$PKG;

import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import org.springframework.http.HttpStatus;

/**
 * Every business error this service can return. Rules (checked by ErrorCodeConventionTest): UPPER_SNAKE_CASE
 * names, a 4xx status (never 5xx), and a plain sentence ending in a period that tells the user what is wrong.
 * Example: ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, "Order not found."),
 */
public enum ${CLS}ErrorCode implements ErrorCode {
    ;

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ${CLS}ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    @Override
    public String code() {
        return name();
    }

    @Override
    public HttpStatus httpStatus() {
        return httpStatus;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }
}
EOF

cat > "$JAVA/config/SecurityConfig.java" <<EOF
package com.multivendor.marketplace.$PKG.config;

import com.multivendor.marketplace.shared.kernel.security.ApiSecurity;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Everything needs a signed-in user (/api/**) or a service token (/internal/**) unless listed here.
 * Add public endpoints explicitly, e.g. registry.requestMatchers(HttpMethod.GET, "/api/v1/things").permitAll();
 * and mark them in Swagger with @SecurityRequirements on the controller method.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, ApiSecurity apiSecurity) throws Exception {
        return apiSecurity.build(http, registry -> {
        });
    }
}
EOF

cat > "$JAVA/config/ApiDocsConfig.java" <<EOF
package com.multivendor.marketplace.$PKG.config;

import com.multivendor.marketplace.$PKG.${CLS}ErrorCode;
import com.multivendor.marketplace.shared.kernel.docs.ErrorCodeRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The error codes this service can return, listed per HTTP status in its API documentation.
 * Add VendorAccessErrorCode.values() here if the service uses VendorAccess.
 */
@Configuration(proxyBeanMethods = false)
public class ApiDocsConfig {

    @Bean
    ErrorCodeRegistry errorCodeRegistry() {
        return ErrorCodeRegistry.of(${CLS}ErrorCode.values());
    }
}
EOF

# ---- Schema -----------------------------------------------------------------------------------------
# Database per marketplace, Liquibase formatted SQL: db/changelog/platform.yaml runs once at start-up in "public" of
# the service's own database (platform tables only); db/changelog/tenant.yaml runs in the service's schema inside
# every marketplace's own database mvm_t_<uuid> (shared-persistence SchemaMigrator) when the marketplace is created,
# and in the background or on first use after an upgrade. Domain tables go in the tenant changelog, never in public.
cat > "$RES/db/changelog/platform/001-platform.sql" <<'EOF'
--liquibase formatted sql

--changeset mvm:__SHORT__-platform-001 splitStatements:false
-- __SVC__: tables shared by all marketplaces, in the public schema (do not change; add domain tables to
-- db/changelog/tenant instead).

-- Transactional outbox (shared-persistence OutboxPublisher/OutboxRelay): events this service publishes, with the
-- marketplace each belongs to.
create table outbox_events (
    id           uuid primary key,
    event_type   varchar(100) not null,
    aggregate_id varchar(100) not null,
    payload      jsonb        not null,
    occurred_at  timestamptz  not null,
    tenant_id    varchar(36)
);

create table outbox_deliveries (
    event_id        uuid        not null references outbox_events (id) on delete cascade,
    subscriber      varchar(60) not null,
    attempts        integer     not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz not null,
    lease_until     timestamptz,
    delivered_at    timestamptz,
    last_error      varchar(500),
    primary key (event_id, subscriber)
);

create index ix_outbox_deliveries_due on outbox_deliveries (next_attempt_at) where delivered_at is null;
create index ix_outbox_events_occurred on outbox_events (occurred_at);

-- Inbox (shared-persistence InboundEventService): ids of events already processed, so redelivery is a no-op. Every
-- service needs it: tenant-service announces new marketplaces and plan changes to all of them.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);

-- Marketplaces this service holds data for (shared-persistence MarketplaceRegistry).
create table tenant_schemas (
    tenant_key  varchar(36) primary key check (tenant_key = 'platform' or tenant_key ~ '^[0-9a-f-]{36}$'),
    schema_name varchar(63) not null unique,
    migrated_at timestamptz not null
);
EOF
sed -i -e "s/__SVC__/$SVC/" -e "s/__SHORT__/${SVC%-service}/" "$RES/db/changelog/platform/001-platform.sql"

cat > "$RES/db/changelog/tenant/001-${PKG}-service.sql" <<'EOF'
--liquibase formatted sql

--changeset mvm:__SHORT__-tenant-001 splitStatements:false
-- __SVC__: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- ---- platform tables (do not change) ------------------------------------------------------------------

-- Append-only audit trail (shared-persistence AuditTrail), written in the same transaction as the change.
create table audit_log (
    id          uuid primary key,
    occurred_at timestamptz  not null,
    actor       varchar(100) not null,
    action      varchar(100) not null,
    entity_type varchar(100) not null,
    entity_id   varchar(100) not null,
    trace_id    varchar(64),
    details     jsonb        not null default '{}'::jsonb
);

create index ix_audit_log_entity on audit_log (entity_type, entity_id, occurred_at);

create function forbid_append_only_change() returns trigger
    language plpgsql as
$$
begin
    raise exception '% is append-only', tg_table_name;
end;
$$;

-- Attach the same trigger to every history table the domain adds.
create trigger trg_audit_log_append_only
    before update or delete on audit_log
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (shared-persistence QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
EOF
sed -i -e "s/__SVC__/$SVC/" -e "s/__SHORT__/${SVC%-service}/" "$RES/db/changelog/tenant/001-${PKG}-service.sql"

# Master changelogs: list every file in order; add new ones at the end, never edit one that has run.
cat > "$RES/db/changelog/platform.yaml" <<EOF
databaseChangeLog:
  - include:
      file: db/changelog/platform/001-platform.sql
  - include:
      file: db/changelog/shared/platform.yaml
EOF
cat > "$RES/db/changelog/tenant.yaml" <<EOF
databaseChangeLog:
  - include:
      file: db/changelog/tenant/001-${PKG}-service.sql
EOF

cat > "$RES/mapper/${CLS}QueryMapper.xml" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "https://mybatis.org/dtd/mybatis-3-mapper.dtd">
<!-- Read-side SQL (listings, search, reports). Only #{...} parameters, never \${...}; sorting through a fixed <choose>. -->
<mapper namespace="com.multivendor.marketplace.$PKG.query.${CLS}QueryMapper">
</mapper>
EOF
cat > "$JAVA/query/${CLS}QueryMapper.java" <<EOF
package com.multivendor.marketplace.$PKG.query;

import org.apache.ibatis.annotations.Mapper;

/** Read-only queries returning flat records. SQL in {@code resources/mapper/${CLS}QueryMapper.xml}. */
@Mapper
public interface ${CLS}QueryMapper {
}
EOF

# ---- Configuration ----------------------------------------------------------------------------------
cat > "$RES/application.yaml" <<EOF
# ${CLS} service: $DESC
# This file holds what is true in every environment. Environment-specific values have no default here:
# application-<local|development|uat|production>.yaml supplies them, or the environment does.
server:
  port: \${${ENV}_PORT:$PORT}
  shutdown: graceful
  forward-headers-strategy: native
  error:
    whitelabel:
      enabled: false

spring:
  application:
    name: $SVC
  threads:
    virtual:
      enabled: true
  datasource:
    url: \${${ENV}_DB_URL}
    username: \${${ENV}_DB_USERNAME:$DB}
    password: \${${ENV}_DB_PASSWORD}
    hikari:
      schema: ${SVC%-service}_platform
      maximum-pool-size: 10
  jpa:
    open-in-view: false
    hibernate:
      # Validation would check public only; each marketplace's schema is checked by its migrations and tests.
      ddl-auto: none
    properties:
      hibernate:
        jdbc:
          time_zone: UTC
  liquibase:
    enabled: true
    # Start-up migrates this service's own database only; each marketplace's schema is migrated by
    # shared-persistence (MarketplaceRegistry, MarketplaceMigrations).
    change-log: classpath:db/changelog/platform.yaml
    # This service's own schema in mvm_platform (the control-plane database); never public.
    default-schema: ${SVC%-service}_platform

mybatis:
  mapper-locations: classpath:mapper/*.xml

mvm:
  http:
    max-request-size: 256KB
  support:
    contact-email: \${SUPPORT_EMAIL}
  security:
    jwt:
      issuer: \${JWT_ISSUER}
      jwk-set-uri: \${AUTH_URL}/.well-known/jwks.json
      audiences: [ mvm-api, mvm-internal ]
  # Schema per marketplace; plans and features come from tenant-service (see docs/architecture/tenancy-plans-payments.md).
  tenancy:
    enabled: true
    database-per-marketplace: true
    tenant-url: \${TENANT_URL}
  internal-client:
    token-uri: \${AUTH_URL}/internal/v1/auth/service-token
    client-id: $SVC
    client-secret: \${${ENV}_SERVICE_CLIENT_SECRET}
  # Uncomment when the service checks vendor membership (VendorAccess):
  # vendor-access:
  #   vendor-url: \${VENDOR_URL}
  # Uncomment when the service publishes events. Declare EVERY type it publishes ([ ] if no consumer yet):
  # outbox:
  #   source: $SVC
  #   subscribers:
  #     $NAME.something-happened: [ other-service ]
  #   endpoints:
  #     other-service: \${OTHER_URL}

management:
  endpoints:
    web:
      exposure:
        include: health
  endpoint:
    health:
      probes:
        enabled: true
      show-details: never

logging:
  pattern:
    correlation: "[%X{traceId:-}] "
EOF
cat > "$RES/application-local.yaml" <<EOF
# Local development against infra/docker-compose.yml (Postgres on localhost:5433, services on localhost).
# The keys below are defaults for the variables that application.yaml requires; a real environment
# variable with the same name still wins. Secrets are never defaulted: export them from .env.
${ENV}_DB_URL: jdbc:postgresql://localhost:5433/mvm_platform
JWT_ISSUER: mvm-auth
SUPPORT_EMAIL: acc@xyz.com
AUTH_URL: http://localhost:8081
TENANT_URL: http://localhost:8089

management:
  endpoint:
    health:
      show-details: always

logging:
  level:
    com.multivendor.marketplace: DEBUG

# "Try it out" in the gateway's Swagger UI sends requests through the gateway.
mvm:
  api-docs:
    server-url: http://localhost:8088
EOF
for p in development uat production; do cp "$TEMPLATE/src/main/resources/application-$p.yaml" "$RES/"; done

cat > "$DIR/src/test/resources/application-test.yaml" <<EOF
# Test-only values. Real deployments supply these through the environment.
JWT_ISSUER: mvm-auth
SUPPORT_EMAIL: support@himalbazaar.test
AUTH_URL: http://localhost:1
TENANT_URL: http://localhost:1
mvm:
  internal-client:
    client-secret: test-$NAME-service-secret-0123456789abcdef
EOF

# ---- Tests ------------------------------------------------------------------------------------------
sed -e "s/package com.multivendor.marketplace.device;/package com.multivendor.marketplace.$PKG;/" \
    -e "s/DeviceTestSupport/${CLS}TestSupport/g" "$TEMPLATE/src/test/java/com/multivendor/marketplace/device/DeviceTestSupport.java" \
    > "$TEST/${CLS}TestSupport.java"

cat > "$DIR/src/test/resources/junit-platform.properties" <<'EOF'
# Runs every test inside the test marketplace (shared-test TestTenantExtension).
junit.jupiter.extensions.autodetection.enabled=true
EOF

cat > "$TEST/TenantProvisioningTest.java" <<EOF
package com.multivendor.marketplace.$PKG;

import com.multivendor.marketplace.shared.test.TenantProvisioningCheck;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** A new marketplace gets its schema here when tenant-service announces it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(${CLS}TestSupport.class)
class TenantProvisioningTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    @Test
    void aNewMarketplaceIsSetUpWhenTenantServiceAnnouncesIt() throws Exception {
        // Replace audit_log with a domain table once the service has one.
        TenantProvisioningCheck.newMarketplaceIsSetUp(mvc, jdbc,
                ${CLS}TestSupport.serviceToken("tenant-service", "internal events.deliver"), "audit_log");
    }
}
EOF

cat > "$TEST/ErrorCodeConventionTest.java" <<EOF
package com.multivendor.marketplace.$PKG;

import com.multivendor.marketplace.shared.kernel.error.CommonErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCode;
import com.multivendor.marketplace.shared.kernel.error.ErrorCodeRules;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

/** Wording and uniqueness rules for every error this service can return (see ApiMessages). */
class ErrorCodeConventionTest {

    @Test
    void errorCodesFollowThePlatformConventions() {
        ErrorCodeRules.verify(Stream.of(CommonErrorCode.values(), ${CLS}ErrorCode.values())
                .flatMap(Stream::of).toArray(ErrorCode[]::new));
    }
}
EOF

cat > "$TEST/ApiDocsTest.java" <<EOF
package com.multivendor.marketplace.$PKG;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The published API description matches the code: groups, envelope, error codes, security.
 * Once endpoints exist, also assert that the document is not empty and names one of this service's error codes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(${CLS}TestSupport.class)
class ApiDocsTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;

    @Test
    void publicDocumentHoldsOnlyPublicEndpointsWithTheErrorEnvelope() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/public")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.path("paths").propertyNames()).allMatch(p -> p.startsWith("/api/"));
        // Every operation documents the unexpected-failure response with the shared error schema.
        doc.path("paths").forEach(item -> item.forEach(op ->
                assertThat(op.at("/responses/500/content/application~1json/schema/\$ref").asString())
                        .isEqualTo("#/components/schemas/ApiErrorResponse")));
    }

    @Test
    void internalDocumentHoldsOnlyServiceEndpoints() throws Exception {
        JsonNode doc = json.readTree(mvc.perform(get("/v3/api-docs/internal")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(doc.path("paths").propertyNames()).allMatch(p -> p.startsWith("/internal/"));
    }
}
EOF

# ---- Next steps -------------------------------------------------------------------------------------
cat <<EOF

Created $SVC (package com.multivendor.marketplace.$PKG, port $PORT, database $DB).

Build it:   scripts/install-shared.sh && (cd $SVC && ./mvnw verify)

Wire it into the platform (see the skill's reference/wiring.md for exact snippets):
  1. auth-service application.yaml  mvm.auth.service-clients.$SVC (secret \${${ENV}_SERVICE_CLIENT_SECRET}, scopes
     including tenant.read and tenant.provisioning)
     + test secret in auth-service src/test/resources/application-test.yaml
  2. infra/postgres/init/01-create-platform-database.sh   service_login $DB "\${${ENV}_DB_PASSWORD:?...}" ${SVC%-service}_platform
  3. infra/docker-compose.yml   postgres env ${ENV}_DB_PASSWORD, a $SVC service, gateway depends_on,
     ${ENV}_URL: http://$SVC:$PORT in x-common-env, ${ENV}_SERVICE_CLIENT_SECRET on auth-service
  4. .env.example + scripts/generate-dev-secrets.sh   ${ENV}_DB_PASSWORD, ${ENV}_SERVICE_CLIENT_SECRET
  5. gateway-service   route(s) for its /api/v1/... paths, a $SVC-docs route, a springdoc.swagger-ui.urls entry,
     ${ENV}_URL in application-local.yaml and src/test/resources/application-test.yaml
  6. tenant-service application.yaml   add $SVC to mvm.tenant.services, to the tenant.created and
     tenant.entitlements-changed subscribers, and \${${ENV}_URL} to the outbox endpoints (+ local/test yaml)
  7. README.md   the services table (port $PORT)
EOF
