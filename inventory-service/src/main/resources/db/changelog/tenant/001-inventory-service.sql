--liquibase formatted sql

--changeset mvm:inventory-tenant-001 splitStatements:false
-- inventory-service: per-marketplace tables. Runs once in every tenant schema (t_<id>), with only that schema on the
-- search path: name objects from extensions with their schema (public.gin_trgm_ops).
create table stock_items (
    variant_id          uuid primary key,
    product_id          uuid        not null,
    vendor_id           uuid        not null,
    sku                 varchar(64) not null,
    physical            integer     not null default 0 check (physical >= 0),
    reserved            integer     not null default 0 check (reserved >= 0),
    -- Damaged or defective units, kept for the record and never sold (guide 5.6).
    damaged             integer     not null default 0 check (damaged >= 0),
    low_stock_threshold integer     not null default 5 check (low_stock_threshold between 0 and 100000),
    created_at          timestamptz not null,
    updated_at          timestamptz not null,
    version             bigint      not null default 0,
    -- The last line of defence against overselling (guide 5.4).
    constraint ck_stock_reserved_within_physical check (reserved <= physical)
);

create index ix_stock_items_vendor on stock_items (vendor_id, sku);
create index ix_stock_items_vendor_low on stock_items (vendor_id) where physical - reserved <= low_stock_threshold;
create index ix_stock_items_sku_trgm on stock_items using gin (lower(sku) public.gin_trgm_ops);

-- Every change has a recorded cause (guide 5.5). Never changed once written.
create table stock_movements (
    id             uuid primary key,
    variant_id     uuid         not null references stock_items (variant_id),
    vendor_id      uuid         not null,
    movement_type  varchar(30)  not null,
    physical_delta integer      not null,
    reserved_delta integer      not null,
    damaged_delta  integer      not null,
    physical_after integer      not null,
    reserved_after integer      not null,
    damaged_after  integer      not null,
    reason         varchar(500),
    reference      varchar(100),
    actor          varchar(100) not null,
    created_at     timestamptz  not null
);

create index ix_stock_movements_variant on stock_movements (variant_id, created_at desc, id desc);
-- A return is counted once, however often it is reported.
create unique index ux_stock_movements_return on stock_movements (reference, variant_id)
    where movement_type in ('RETURN_RESTOCK', 'RETURN_DAMAGED');

-- Units held for an order until dispatch, cancellation or expiry (guide 5.3, 5.4).
create table reservations (
    id         uuid primary key,
    reference  varchar(100) not null unique,
    status     varchar(20)  not null check (status in ('ACTIVE', 'CLOSED')),
    expires_at timestamptz,
    created_at timestamptz  not null,
    updated_at timestamptz  not null,
    version    bigint       not null default 0
);

create index ix_reservations_expiry on reservations (expires_at) where status = 'ACTIVE' and expires_at is not null;

create table reservation_lines (
    reservation_id uuid        not null references reservations (id),
    variant_id     uuid        not null references stock_items (variant_id),
    quantity       integer     not null check (quantity > 0),
    status         varchar(20) not null check (status in ('RESERVED', 'DISPATCHED', 'RELEASED', 'EXPIRED')),
    updated_at     timestamptz not null,
    primary key (reservation_id, variant_id)
);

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
create trigger trg_stock_movements_append_only
    before update or delete on stock_movements
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
