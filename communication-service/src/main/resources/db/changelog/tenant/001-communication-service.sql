--liquibase formatted sql

--changeset mvm:communication-tenant-001 splitStatements:false
-- communication-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- ---- one-time codes ------------------------------------------------------------------------------------

-- Codes sent by email to prove an address or reset a password. Only a keyed hash is stored, never the code.
-- A new code replaces the user's previous one for the same purpose (expires_at is moved to now).
create table one_time_codes (
    id         uuid primary key,
    purpose    varchar(30) not null check (purpose in ('EMAIL_VERIFICATION', 'PASSWORD_RESET')),
    user_id    uuid        not null,
    code_hash  varchar(64) not null,
    attempts   integer     not null default 0 check (attempts >= 0),
    expires_at timestamptz not null,
    used_at    timestamptz,
    created_at timestamptz not null,
    check (expires_at > created_at - interval '1 second')
);

create index ix_one_time_codes_user on one_time_codes (user_id, purpose, created_at desc);
create index ix_one_time_codes_created on one_time_codes (created_at);

-- ---- notifications -------------------------------------------------------------------------------------

-- Something to tell someone, recorded from an event: a user directly, or the members of a store holding a permission
-- (resolved later, outside the event's transaction).
create table notification_requests (
    id           uuid primary key,
    event_id     uuid        not null,
    kind         varchar(40) not null,
    user_id      uuid,
    vendor_id    uuid,
    permission   varchar(40),
    params       jsonb       not null default '{}'::jsonb,
    status       varchar(10) not null check (status in ('PENDING', 'DONE', 'FAILED')),
    created_at   timestamptz not null,
    processed_at timestamptz,
    check ((user_id is null) <> (vendor_id is null)),
    check ((vendor_id is null) = (permission is null))
);

create unique index ux_notification_requests_event on notification_requests (event_id, kind, coalesce(user_id, vendor_id));
create index ix_notification_requests_created on notification_requests (created_at);

-- What a user sees in the app's notification list. Text is plain (never HTML); link is a path in the frontend.
create table notifications (
    id         uuid primary key,
    request_id uuid         not null references notification_requests (id) on delete cascade,
    user_id    uuid         not null,
    kind       varchar(40)  not null,
    title      varchar(150) not null,
    body       varchar(600) not null,
    link       varchar(300),
    created_at timestamptz  not null,
    read_at    timestamptz,
    unique (request_id, user_id)
);

create index ix_notifications_user on notifications (user_id, created_at desc, id desc);
create index ix_notifications_unread on notifications (user_id) where read_at is null;

-- One notification by one channel. SKIPPED: nothing to send to (no device registered, account disabled).
create table deliveries (
    id              uuid primary key,
    notification_id uuid        not null references notifications (id) on delete cascade,
    channel         varchar(10) not null check (channel in ('EMAIL', 'PUSH')),
    status          varchar(10) not null check (status in ('PENDING', 'SENT', 'SKIPPED', 'FAILED')),
    attempts        integer     not null default 0 check (attempts >= 0),
    last_error      varchar(300),
    sent_at         timestamptz,
    created_at      timestamptz not null,
    updated_at      timestamptz not null,
    unique (notification_id, channel)
);

create index ix_deliveries_status on deliveries (status, created_at) where status in ('PENDING', 'FAILED');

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
