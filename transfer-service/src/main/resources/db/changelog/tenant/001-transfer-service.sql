--liquibase formatted sql

--changeset mvm:transfer-tenant-001 splitStatements:false
-- transfer-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- Transfers of stock between two of a store's warehouses. inventory-service owns the stock itself: it takes the units
-- out of the source when a transfer is dispatched and books what arrived into the destination when it is received,
-- both keyed by the transfer number. DISPATCHING and RECEIVING mean that call is under way (or must be retried).
create sequence transfer_number_seq;

create table transfers (
    id                  uuid primary key,
    vendor_id           uuid         not null,
    number              varchar(20)  not null unique,
    from_warehouse_id   uuid         not null,
    from_warehouse_name varchar(80)  not null,
    from_warehouse_code varchar(20)  not null,
    to_warehouse_id     uuid         not null,
    to_warehouse_name   varchar(80)  not null,
    to_warehouse_code   varchar(20)  not null,
    status              varchar(20)  not null
        check (status in ('DRAFT', 'DISPATCHING', 'IN_TRANSIT', 'RECEIVING', 'RECEIVED', 'CANCELLED')),
    note                varchar(500),
    created_by          uuid         not null,
    dispatched_at       timestamptz,
    dispatched_by       uuid,
    received_at         timestamptz,
    received_by         uuid,
    receipt_note        varchar(500),
    cancelled_at        timestamptz,
    cancelled_by        uuid,
    cancel_reason       varchar(500),
    created_at          timestamptz  not null,
    updated_at          timestamptz  not null,
    version             bigint       not null default 0,
    check (from_warehouse_id <> to_warehouse_id),
    check (status not in ('IN_TRANSIT', 'RECEIVING', 'RECEIVED') or (dispatched_at is not null and dispatched_by is not null)),
    check (status <> 'RECEIVED' or (received_at is not null and received_by is not null)),
    check (status <> 'CANCELLED' or (cancelled_at is not null and cancelled_by is not null and cancel_reason is not null))
);

create index ix_transfers_vendor on transfers (vendor_id, created_at desc, id desc);
create index ix_transfers_vendor_status on transfers (vendor_id, status, created_at desc);
create index ix_transfers_from on transfers (from_warehouse_id);
create index ix_transfers_to on transfers (to_warehouse_id);

-- received/damaged are set when the receipt is recorded; quantity - received - damaged went missing on the way.
create table transfer_lines (
    transfer_id uuid        not null references transfers (id),
    position    integer     not null check (position >= 0),
    variant_id  uuid        not null,
    product_id  uuid        not null,
    sku         varchar(64) not null,
    quantity    integer     not null check (quantity between 1 and 100000),
    received    integer check (received >= 0),
    damaged     integer check (damaged >= 0),
    primary key (transfer_id, position),
    -- Deferred: replacing a draft's lines rewrites rows by position, which may briefly repeat a variant.
    unique (transfer_id, variant_id) deferrable initially deferred,
    check ((received is null) = (damaged is null)),
    check (received is null or received + damaged <= quantity)
);

create table transfer_status_history (
    id          uuid primary key,
    transfer_id uuid         not null references transfers (id),
    from_status varchar(20),
    to_status   varchar(20)  not null,
    actor       varchar(100) not null,
    note        varchar(500),
    created_at  timestamptz  not null
);

create index ix_transfer_status_history_transfer on transfer_status_history (transfer_id, created_at, id);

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
create trigger trg_transfer_status_history_append_only
    before update or delete on transfer_status_history
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (shared-persistence QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
