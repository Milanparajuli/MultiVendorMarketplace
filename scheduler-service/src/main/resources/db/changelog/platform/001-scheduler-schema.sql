--liquibase formatted sql

--changeset mvm:scheduler-platform-001 splitStatements:false
-- scheduler-service: when each marketplace's background jobs run, and how each run went. Platform level (one
-- schema, like tenant-service): the super-admin configures every marketplace here. The jobs themselves live in
-- the services that own the data (common-data TenantJob); this service only decides when and records outcomes.

-- ---- marketplaces ----------------------------------------------------------------------------------------

-- The marketplaces jobs run for, kept in step with tenant-service (sync every minute). Only ACTIVE, OVERDUE and
-- SUSPENDED marketplaces get runs: a PROVISIONING one is not ready, a TERMINATED one is gone.
create table marketplaces (
    tenant_id  uuid primary key,
    slug       varchar(40) not null,
    status     varchar(20) not null check (status in ('PROVISIONING', 'ACTIVE', 'OVERDUE', 'SUSPENDED', 'TERMINATED')),
    synced_at  timestamptz not null
);

-- ---- schedules -------------------------------------------------------------------------------------------

-- One row per marketplace and job: the super-admin's choices (override, pause) and where the job stands now.
-- A schedule override is either a fixed interval or a cron expression in the marketplace's time zone.
create table tenant_jobs (
    tenant_id            uuid         not null references marketplaces (tenant_id),
    job_key              varchar(80)  not null check (job_key ~ '^[a-z][a-z0-9-]*\.[a-z][a-z0-9-]*$'),
    every_seconds        integer check (every_seconds between 1 and 2678400),
    cron                 varchar(100),
    schedule_reason      varchar(300),
    schedule_set_by      varchar(100),
    schedule_set_at      timestamptz,
    paused               boolean      not null default false,
    pause_reason         varchar(300),
    paused_until         timestamptz,
    paused_by            varchar(100),
    pushed_pause         boolean,
    next_run_at          timestamptz,
    manual_requested_at  timestamptz,
    lease_until          timestamptz,
    consecutive_failures integer      not null default 0 check (consecutive_failures >= 0),
    last_run_id          uuid,
    last_outcome         varchar(20),
    last_note            varchar(400),
    last_started_at      timestamptz,
    last_finished_at     timestamptz,
    last_succeeded_at    timestamptz,
    primary key (tenant_id, job_key),
    constraint ck_tenant_jobs_one_schedule check (every_seconds is null or cron is null),
    constraint ck_tenant_jobs_override_has_reason check ((every_seconds is null and cron is null) or schedule_reason is not null),
    constraint ck_tenant_jobs_pause_has_reason check (not paused or pause_reason is not null)
);

-- What the dispatcher claims: due, not leased.
create index ix_tenant_jobs_due on tenant_jobs (next_run_at) where next_run_at is not null;
-- Pauses not yet acknowledged by the owning service.
create index ix_tenant_jobs_push on tenant_jobs (job_key) where pushed_pause is distinct from paused;

-- A job switched off everywhere (e.g. while its service is being repaired).
create table job_pauses (
    job_key   varchar(80)  primary key,
    reason    varchar(300) not null,
    paused_by varchar(100) not null,
    paused_at timestamptz  not null
);

-- ---- runs ------------------------------------------------------------------------------------------------

-- Every run asked of a service, with its outcome. Kept 30 days.
create table job_runs (
    id           uuid primary key,
    tenant_id    uuid         not null,
    job_key      varchar(80)  not null,
    service      varchar(60)  not null,
    trigger      varchar(20)  not null check (trigger in ('SCHEDULED', 'MANUAL')),
    status       varchar(20)  not null check (status in ('RUNNING', 'SUCCEEDED', 'SKIPPED', 'FAILED', 'UNREACHABLE', 'ABANDONED')),
    processed    integer      check (processed >= 0),
    more         boolean,
    note         varchar(400),
    requested_by varchar(100),
    started_at   timestamptz  not null,
    finished_at  timestamptz,
    millis       bigint,
    constraint ck_job_runs_finished check ((status = 'RUNNING') = (finished_at is null))
);

create index ix_job_runs_tenant on job_runs (tenant_id, job_key, started_at desc, id desc);
create index ix_job_runs_recent on job_runs (started_at desc, id desc);
create index ix_job_runs_running on job_runs (started_at) where status = 'RUNNING';

-- ---- platform tables -------------------------------------------------------------------------------------

-- Inbox (common-data InboundEventService): tenant-service announces plan and status changes.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);

-- Append-only audit trail (common-data AuditTrail): every schedule change, pause and manual run.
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

create trigger trg_audit_log_append_only
    before update or delete on audit_log
    for each statement execute function forbid_append_only_change();
