--liquibase formatted sql

--changeset mvm:communication-tenant-003 splitStatements:false
-- The marketplace's due work (EXPAND a notification request, SEND a message). It used to be one cross-marketplace
-- queue in the service's own database; it now lives with the marketplace's data, in its own database.
create table work_items (
    id              uuid primary key,
    tenant_key      varchar(36) not null check (tenant_key ~ '^[0-9a-f-]{36}$'),
    task            varchar(10) not null check (task in ('EXPAND', 'SEND')),
    ref_id          uuid        not null,
    attempts        integer     not null default 0 check (attempts >= 0),
    -- Due time; while being worked on, the end of the worker's lease.
    next_attempt_at timestamptz not null,
    last_error      varchar(300),
    created_at      timestamptz not null,
    unique (task, ref_id)
);

create index ix_work_items_due on work_items (next_attempt_at);
