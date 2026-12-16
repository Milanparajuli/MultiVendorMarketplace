--liquibase formatted sql

--changeset mvm:shared-platform-001 splitStatements:false
-- How far each marketplace's schema is migrated for this service (shared-persistence TenantSchemas and
-- MarketplaceMigrations): the number of changes run, the last one, and why the last attempt failed.
alter table tenant_schemas
    add column changesets        integer      not null default 0,
    add column changelog_version varchar(255),
    add column status            varchar(12)  not null default 'READY' check (status in ('READY', 'FAILED')),
    add column error             varchar(2000),
    add column attempts          integer      not null default 0,
    add column next_attempt_at   timestamptz;

create index ix_tenant_schemas_behind on tenant_schemas (changesets, next_attempt_at);
