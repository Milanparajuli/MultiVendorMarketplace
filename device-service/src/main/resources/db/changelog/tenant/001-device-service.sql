--liquibase formatted sql

--changeset mvm:device-tenant-001 splitStatements:false
-- device-service: per-marketplace tables. Runs once in every tenant schema (t_<id>), with only that schema on the
-- search path: name objects from extensions with their schema (public.gin_trgm_ops).
-- Device service schema: the devices each user signs in from, and the sign-in history (success and failure).
-- Fed by auth-service events; rows are keyed so that a repeated or late event changes nothing.

create table devices (
    id               uuid primary key,
    user_id          uuid         not null,
    -- The id the app generated and sends as X-Device-Id.
    device_id        varchar(64)  not null,
    name             varchar(80),
    platform         varchar(20),
    app_version      varchar(32),
    user_agent       varchar(255),
    last_ip          varchar(45),
    first_seen_at    timestamptz  not null,
    last_seen_at     timestamptz  not null,
    last_sign_in_at  timestamptz,
    signed_out_at    timestamptz,
    -- For notifications (FCM/APNs token); cleared when the device is signed out.
    push_token       varchar(512),
    push_token_at    timestamptz,
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null,
    version          bigint       not null default 0,
    unique (user_id, device_id)
);

create index ix_devices_user on devices (user_id, last_seen_at desc);

-- One row per sign-in, failed sign-in or sign-out. The id is the event id, so a redelivery is a no-op.
create table login_events (
    id          uuid primary key,
    user_id     uuid,
    event_type  varchar(20)  not null check (event_type in ('SIGNED_IN', 'SIGN_IN_FAILED', 'SIGNED_OUT')),
    method      varchar(20),
    reason      varchar(40),
    session_id  uuid,
    device_id   varchar(64),
    device_name varchar(80),
    platform    varchar(20),
    app_version varchar(32),
    ip_address  varchar(45),
    user_agent  varchar(255),
    occurred_at timestamptz  not null
);

create index ix_login_events_user on login_events (user_id, occurred_at desc, id desc);
create index ix_login_events_recent on login_events (occurred_at desc, id desc);
create index ix_login_events_ip on login_events (ip_address, occurred_at desc);

-- Append-only audit trail (see common-data AuditTrail).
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
create trigger trg_login_events_append_only
    before update or delete on login_events
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
