--liquibase formatted sql

--changeset mvm:shared-tenant-001 splitStatements:false
-- Tables every service keeps per marketplace, in its schema inside the marketplace's own database
-- (shared-persistence SchemaMigrator, in the same change history as the service's own tables). They hold the marketplace's events and
-- job runs, so they live with its data: an event is recorded in the same transaction as the change that caused it.

-- Transactional outbox (OutboxPublisher / OutboxRelay): events this service publishes for the marketplace.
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

-- Inbox (InboundEventService): ids of events already processed for the marketplace, so redelivery is a no-op.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);

-- Background jobs (JobExecutor): run lease, last outcome, pause, next expected run.
create table job_state (
    tenant_id         varchar(36)  not null,
    job_key           varchar(80)  not null,
    run_id            uuid,
    locked_until      timestamptz,
    paused            boolean      not null default false,
    paused_reason     varchar(300),
    last_trigger      varchar(20),
    last_started_at   timestamptz,
    last_finished_at  timestamptz,
    last_succeeded_at timestamptz,
    last_outcome      varchar(20) check (last_outcome in ('SUCCEEDED', 'SKIPPED', 'FAILED')),
    last_processed    integer,
    last_millis       bigint,
    last_note         varchar(400),
    next_expected_at  timestamptz,
    primary key (tenant_id, job_key)
);
