--liquibase formatted sql

--changeset mvm:auth-tenant-001 splitStatements:false
-- auth-service: per-marketplace tables. Runs once in every tenant schema (t_<id>), with only that schema on the
-- search path: name objects from extensions with their schema (public.gin_trgm_ops).
create table users (
    id                    uuid primary key,
    email                 varchar(254) not null,
    phone                 varchar(16),
    full_name             varchar(120) not null,
    password_hash         varchar(255) not null,
    status                varchar(20)  not null,
    failed_login_attempts integer      not null default 0,
    locked_until          timestamptz,
    last_login_at         timestamptz,
    password_changed_at   timestamptz  not null,
    created_at            timestamptz  not null,
    updated_at            timestamptz  not null,
    version               bigint       not null,
    constraint ck_users_status check (status in ('ACTIVE', 'DISABLED')),
    constraint ck_users_email_lowercase check (email = lower(email)),
    constraint ck_users_failed_attempts check (failed_login_attempts >= 0)
);

create unique index ux_users_email on users (email);
create unique index ux_users_phone on users (phone) where phone is not null;
create index ix_users_email_trgm on users using gin (email public.gin_trgm_ops);
create index ix_users_full_name_trgm on users using gin (full_name public.gin_trgm_ops);
create index ix_users_created on users (created_at desc, id desc);

create table user_roles (
    user_id uuid        not null references users (id) on delete cascade,
    role    varchar(30) not null,
    primary key (user_id, role),
    -- SUPER_ADMIN is meaningful only in the platform schema; auth-service never assigns it or signs it elsewhere.
    constraint ck_user_roles_role check (role in ('CUSTOMER', 'VENDOR_OWNER', 'VENDOR_STAFF', 'MODERATOR', 'FINANCE', 'ADMIN', 'SUPER_ADMIN'))
);

create index ix_user_roles_role on user_roles (role);

create table refresh_tokens (
    id                 uuid primary key,
    user_id            uuid         not null references users (id) on delete cascade,
    family_id          uuid         not null,
    token_hash         varchar(64)  not null,
    expires_at         timestamptz  not null,
    session_expires_at timestamptz  not null,
    revoked_at         timestamptz,
    revoked_reason     varchar(30),
    replaced_by        uuid,
    created_ip         varchar(45),
    user_agent         varchar(255),
    created_at         timestamptz  not null,
    updated_at         timestamptz  not null,
    version            bigint       not null,
    constraint ck_refresh_tokens_revoked check ((revoked_at is null) = (revoked_reason is null))
);

create unique index ux_refresh_tokens_hash on refresh_tokens (token_hash);
create index ix_refresh_tokens_user on refresh_tokens (user_id);
create index ix_refresh_tokens_family on refresh_tokens (family_id);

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
    for each statement execute function forbid_append_only_change();-- Sessions remember the device they were opened on, so one device can be signed out on its own.
alter table refresh_tokens add column device_id varchar(64);
create index ix_refresh_tokens_user_device on refresh_tokens (user_id, device_id) where revoked_at is null;

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
