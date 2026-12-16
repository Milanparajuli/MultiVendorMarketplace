--liquibase formatted sql

--changeset mvm:communication-platform-002 splitStatements:false
-- What the dispatcher has to do next, across all marketplaces: one cheap query finds due work instead of polling every
-- marketplace's schema. Only ids live here; the content (who, what, where) stays in the marketplace's own schema.
--   EXPAND: turn a notification request into notifications for each recipient (resolving a store's members);
--   SEND:   deliver one notification by one channel (email or push).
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
