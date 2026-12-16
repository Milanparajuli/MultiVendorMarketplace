--liquibase formatted sql

--changeset mvm:tenant-platform-003 splitStatements:false
-- Business rules each marketplace may have its own value for (common-core Setting): on the plan, and the
-- super-admin's exceptions for one marketplace. Values are stored in the canonical form Setting.normalize gives;
-- a setting without a row uses its default.

create table plan_settings (
    plan_id uuid        not null references plans (id) on delete cascade,
    setting varchar(40) not null check (setting ~ '^[A-Z][A-Z0-9_]+$'),
    value   varchar(64) not null,
    primary key (plan_id, setting)
);

create table tenant_setting_overrides (
    tenant_id  uuid         not null references tenants (id),
    setting    varchar(40)  not null check (setting ~ '^[A-Z][A-Z0-9_]+$'),
    value      varchar(64)  not null,
    expires_at timestamptz,
    reason     varchar(300) not null,
    set_by     varchar(100) not null,
    set_at     timestamptz  not null,
    primary key (tenant_id, setting)
);

create index ix_setting_overrides_expiry on tenant_setting_overrides (expires_at) where expires_at is not null;
