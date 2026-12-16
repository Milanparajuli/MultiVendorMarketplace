--liquibase formatted sql

--changeset mvm:inventory-platform-002 splitStatements:false
-- Background jobs per marketplace (common-data JobExecutor): run lease, last outcome, pause, next expected run.
-- One row per marketplace and job: the run lease, the last outcome, the pause set by the super-admin, and when
-- scheduler-service will ask next (the fallback runs the job only once that has passed).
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
