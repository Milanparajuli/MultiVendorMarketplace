--liquibase formatted sql

--changeset mvm:communication-platform-001 splitStatements:false
-- communication-service: tables shared by all marketplaces, in the public schema (do not change; add domain tables to
-- db/migration/tenant instead).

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

-- Marketplaces this service holds data for (shared-persistence TenantSchemas).
create table tenant_schemas (
    tenant_key  varchar(36) primary key check (tenant_key = 'platform' or tenant_key ~ '^[0-9a-f-]{36}$'),
    schema_name varchar(63) not null unique,
    migrated_at timestamptz not null
);
