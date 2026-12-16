--liquibase formatted sql

--changeset mvm:finance-tenant-001 splitStatements:false
-- finance-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- ---- store money (docs/working.txt ch. 10-12, docs/architecture/finance-and-accounting.md) ----------------

-- One row per store's part of an order. Stages: PENDING (ordered) → DELIVERED (on hold until its return window
-- ends and the order is paid; then eligible) → IN_SETTLEMENT (locked to one statement) → PAID; or CANCELLED.
create table earnings (
    id                  uuid primary key,  -- the vendor order id
    vendor_id           uuid           not null,
    vendor_name         varchar(150),
    customer_order_id   uuid           not null,
    order_number        varchar(30)    not null,
    stage               varchar(15)    not null check (stage in ('PENDING', 'DELIVERED', 'IN_SETTLEMENT', 'PAID', 'CANCELLED')),
    goods               numeric(14, 2) not null check (goods >= 0),
    commission          numeric(14, 2) not null check (commission >= 0 and commission <= goods),
    -- Returns received before settlement reduce the row itself; after settlement they are adjustments.
    returned_goods      numeric(14, 2) not null default 0 check (returned_goods >= 0 and returned_goods <= goods),
    returned_commission numeric(14, 2) not null default 0 check (returned_commission >= 0 and returned_commission <= commission),
    placed_at           timestamptz    not null,
    delivered_at        timestamptz,
    hold_until          timestamptz,
    statement_id        uuid,
    created_at          timestamptz    not null,
    updated_at          timestamptz    not null,
    version             bigint         not null default 0,
    check ((stage in ('IN_SETTLEMENT', 'PAID')) = (statement_id is not null)),
    check (stage not in ('DELIVERED', 'IN_SETTLEMENT', 'PAID') or delivered_at is not null)
);

create index ix_earnings_vendor on earnings (vendor_id, stage, delivered_at);
create index ix_earnings_order on earnings (customer_order_id);
create index ix_earnings_statement on earnings (statement_id) where statement_id is not null;

-- Customer orders paid in full (an order is settled to stores only once its money is in).
create table paid_orders (
    customer_order_id uuid primary key,
    paid_at           timestamptz not null
);

-- Changes to what a store is owed outside its sales: returns after settlement, penalties, corrections.
-- earning is signed (negative: the store owes it back); commission is the commission it reverses (for VAT).
create table adjustments (
    id           uuid primary key,
    vendor_id    uuid           not null,
    vendor_name  varchar(150),
    kind         varchar(12)    not null check (kind in ('RETURN', 'PENALTY', 'CORRECTION')),
    earning      numeric(14, 2) not null,
    commission   numeric(14, 2) not null default 0,
    source_id    varchar(100)   not null unique,
    description  varchar(300)   not null,
    statement_id uuid,
    created_by   varchar(100)   not null,
    created_at   timestamptz    not null
);

create index ix_adjustments_open on adjustments (vendor_id) where statement_id is null;
alter table adjustments add check (earning <> 0 or commission <> 0);

-- Each received return is applied once, whether it shrank an earning or became an adjustment.
create table applied_returns (
    return_id       uuid primary key,
    vendor_order_id uuid        not null,
    applied_at      timestamptz not null
);

-- A negative result carried into the store's next statement (guide 12.5), never below zero once used.
create table vendor_carry (
    vendor_id  uuid primary key,
    amount     numeric(14, 2) not null check (amount <= 0),
    updated_at timestamptz    not null
);

create table settlements (
    id           uuid primary key,
    number       varchar(30)  not null unique,
    cutoff       timestamptz  not null,
    status       varchar(10)  not null check (status in ('DRAFT', 'APPROVED', 'CANCELLED')),
    prepared_by  varchar(100) not null,
    approved_by  varchar(100),
    approved_at  timestamptz,
    created_at   timestamptz  not null,
    updated_at   timestamptz  not null,
    version      bigint       not null default 0,
    check ((status = 'APPROVED') = (approved_by is not null)),
    check (approved_by is null or approved_by <> prepared_by)
);

-- One settlement is prepared at a time, so no two can claim the same earnings.
create unique index ux_settlements_one_draft on settlements (status) where status = 'DRAFT';

-- Each store's statement in a settlement (guide 12.3). gross_payable = sales − commission + adjustments
-- − VAT on commission + carried_in; TDS is withheld from each payout of it.
create table statements (
    id                    uuid primary key,
    settlement_id         uuid           not null references settlements (id),
    vendor_id             uuid           not null,
    vendor_name           varchar(150)   not null,
    vendor_pan            varchar(20),
    vendor_address        varchar(500),
    orders                integer        not null check (orders >= 0),
    sales                 numeric(14, 2) not null check (sales >= 0),
    commission            numeric(14, 2) not null check (commission >= 0),
    adjustment_earning    numeric(14, 2) not null,
    adjustment_commission numeric(14, 2) not null,
    vat_rate_bps          integer        not null check (vat_rate_bps between 0 and 5000),
    vat_on_commission     numeric(14, 2) not null,
    carried_in            numeric(14, 2) not null check (carried_in <= 0),
    gross_payable         numeric(14, 2) not null,
    tds_rate_bps          integer        not null check (tds_rate_bps between 0 and 5000),
    status                varchar(15)    not null check (status in ('DRAFT', 'HELD', 'PAYABLE', 'PARTLY_PAID', 'PAID', 'NOTHING_TO_PAY', 'CANCELLED')),
    hold_reason           varchar(300),
    paid_gross            numeric(14, 2) not null default 0 check (paid_gross >= 0),
    payout_method         varchar(20),
    payout_account        varchar(200),
    created_at            timestamptz    not null,
    updated_at            timestamptz    not null,
    version               bigint         not null default 0,
    unique (settlement_id, vendor_id),
    check (gross_payable = sales - commission + adjustment_earning - vat_on_commission + carried_in),
    check (paid_gross <= greatest(gross_payable, 0)),
    check (status <> 'HELD' or hold_reason is not null)
);

create index ix_statements_vendor on statements (vendor_id, created_at desc);
create index ix_statements_open on statements (status) where status in ('HELD', 'PAYABLE', 'PARTLY_PAID');

-- Money sent to a store for a statement. net = gross − tds.
create table payouts (
    id            uuid primary key,
    statement_id  uuid           not null references statements (id),
    vendor_id     uuid           not null,
    gross         numeric(14, 2) not null check (gross > 0),
    tds           numeric(14, 2) not null check (tds >= 0 and tds < gross),
    net           numeric(14, 2) not null check (net = gross - tds),
    method        varchar(20)    not null check (method in ('BANK_TRANSFER', 'ESEWA', 'KHALTI')),
    reference     varchar(60)    not null,
    paid_on       date           not null,
    status        varchar(10)    not null check (status in ('PAID', 'FAILED')),
    recorded_by   varchar(100)   not null,
    failed_reason varchar(300),
    failed_by     varchar(100),
    failed_at     timestamptz,
    created_at    timestamptz    not null,
    updated_at    timestamptz    not null,
    version       bigint         not null default 0,
    check ((status = 'FAILED') = (failed_at is not null and failed_reason is not null))
);

create unique index ux_payouts_reference on payouts (method, upper(reference));
create index ix_payouts_statement on payouts (statement_id);

-- TDS withheld on payouts to stores, by date it applies from (Income Tax Act s.95A as amended; to be confirmed by
-- the marketplace's auditor). The rate in force when a settlement is approved applies to its payouts.
create table tds_rates (
    effective_from date        primary key,
    rate_bps       integer     not null check (rate_bps between 0 and 5000),
    section        varchar(60) not null,
    set_by         varchar(100) not null,
    created_at     timestamptz not null
);

insert into tds_rates (effective_from, rate_bps, section, set_by, created_at)
values ('2025-07-17', 100, 'Income Tax Act 2058 s.95A (e-commerce operator)', 'system', now());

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
