--liquibase formatted sql

--changeset mvm:vendor-platform-001 splitStatements:false
-- vendor-service: tables shared by all marketplaces, in the public schema. Rows carry their tenant where it matters.
-- Vendor service schema: vendors, their review history, agreements, staff and payout accounts.

-- Trigram indexes make substring search (ILIKE '%term%') use an index instead of scanning every row.
create extension if not exists pg_trgm;-- Transactional outbox: events are written in the same transaction as the change that caused them and
-- delivered afterwards, at least once, to each subscriber (see platform-commons OutboxRelay).
create table outbox_events (
    id           uuid primary key,
    event_type   varchar(100) not null,
    aggregate_id varchar(100) not null,
    payload      jsonb        not null,
    occurred_at  timestamptz  not null
);

create table outbox_deliveries (
    event_id        uuid         not null references outbox_events (id) on delete cascade,
    subscriber      varchar(60)  not null,
    attempts        integer      not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz  not null,
    lease_until     timestamptz,
    delivered_at    timestamptz,
    last_error      varchar(500),
    primary key (event_id, subscriber)
);

create index ix_outbox_deliveries_due on outbox_deliveries (next_attempt_at) where delivered_at is null;
create index ix_outbox_events_occurred on outbox_events (occurred_at);

-- The outbox records which marketplace an event belongs to; the relay puts it in the envelope.
alter table outbox_events add column tenant_id varchar(36);

-- Marketplaces this service holds data for (common-data TenantSchemas).
create table tenant_schemas (
    tenant_key  varchar(36) primary key check (tenant_key = 'platform' or tenant_key ~ '^[0-9a-f-]{36}$'),
    schema_name varchar(63) not null unique,
    migrated_at timestamptz not null
);

-- Events received (tenant-service tells every service about new marketplaces and plan changes); one row per
-- event id makes a redelivery a no-op.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);
