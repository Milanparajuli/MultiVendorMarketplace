--liquibase formatted sql

--changeset mvm:device-platform-001 splitStatements:false
-- device-service: tables shared by all marketplaces, in the public schema. Rows carry their tenant where it matters.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);

-- Marketplaces this service holds data for (common-data TenantSchemas).
create table tenant_schemas (
    tenant_key  varchar(36) primary key check (tenant_key = 'platform' or tenant_key ~ '^[0-9a-f-]{36}$'),
    schema_name varchar(63) not null unique,
    migrated_at timestamptz not null
);
