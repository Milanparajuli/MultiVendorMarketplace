--liquibase formatted sql

--changeset mvm:accounting-tenant-001 splitStatements:false
-- accounting-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- ---- the books --------------------------------------------------------------------------------------------
-- Double entry (docs/working.txt ch. 13, docs/architecture/finance-and-accounting.md). Posted entries are never
-- changed or deleted: corrections are reversing entries. Every entry balances (checked at commit by a trigger).

create table accounts (
    id          uuid primary key,
    code        varchar(10)  not null unique check (code ~ '^[0-9]{4,10}$'),
    name        varchar(120) not null,
    type        varchar(10)  not null check (type in ('ASSET', 'LIABILITY', 'EQUITY', 'INCOME', 'EXPENSE')),
    -- Control accounts are posted only by the system (store payables, customer advances, VAT, TDS, ...).
    system      boolean      not null default false,
    active      boolean      not null default true,
    description varchar(300),
    created_at  timestamptz  not null,
    updated_at  timestamptz  not null,
    version     bigint       not null default 0
);

-- Nepal's fiscal year: Shrawan 1 to Ashadh end (Bikram Sambat). label e.g. '2082/83'.
create table fiscal_years (
    id         uuid primary key,
    bs_year    integer     not null unique check (bs_year between 2070 and 2100),
    label      varchar(7)  not null unique,
    starts_on  date        not null,
    ends_on    date        not null check (ends_on > starts_on),
    status     varchar(10) not null check (status in ('OPEN', 'CLOSED')),
    closed_at  timestamptz,
    closed_by  varchar(100),
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null default 0,
    check ((status = 'CLOSED') = (closed_at is not null))
);

-- The 12 BS months of a fiscal year: number 1 = Shrawan ... 12 = Ashadh.
create table periods (
    id             uuid primary key,
    fiscal_year_id uuid        not null references fiscal_years (id),
    number         integer     not null check (number between 1 and 12),
    bs_year        integer     not null,
    bs_month       integer     not null check (bs_month between 1 and 12),
    starts_on      date        not null,
    ends_on        date        not null check (ends_on >= starts_on),
    status         varchar(10) not null check (status in ('OPEN', 'CLOSED')),
    closed_at      timestamptz,
    closed_by      varchar(100),
    created_at     timestamptz not null,
    updated_at     timestamptz not null,
    version        bigint      not null default 0,
    unique (fiscal_year_id, number),
    unique (starts_on),
    check ((status = 'CLOSED') = (closed_at is not null))
);

-- Gap-free numbers per fiscal year (journal vouchers, invoices, credit notes), allocated under a row lock.
create table document_sequences (
    kind        varchar(20) not null,
    fiscal_year varchar(7)  not null,
    next_value  bigint      not null check (next_value >= 1),
    primary key (kind, fiscal_year)
);

create table journal_entries (
    id            uuid primary key,
    number        varchar(30)  not null unique,
    entry_date    date         not null,
    period_id     uuid         not null references periods (id),
    -- AUTO: from another service's event; MANUAL: a person's voucher (second-person approval); REVERSAL; CLOSING.
    kind          varchar(10)  not null check (kind in ('AUTO', 'MANUAL', 'REVERSAL', 'CLOSING')),
    -- What caused it, e.g. ('order.vendor-order-delivered', '<vendor order id>'): one entry per source.
    source_type   varchar(60)  not null,
    source_id     varchar(100) not null,
    reference     varchar(60),
    description   varchar(300) not null,
    reverses_id   uuid references journal_entries (id),
    prepared_by   varchar(100) not null,
    approved_by   varchar(100),
    posted_at     timestamptz  not null,
    unique (source_type, source_id),
    check (kind <> 'MANUAL' or (approved_by is not null and approved_by <> prepared_by)),
    check ((kind = 'REVERSAL') = (reverses_id is not null))
);

create index ix_journal_entries_date on journal_entries (entry_date, number);
create unique index ux_journal_entries_reversed on journal_entries (reverses_id) where reverses_id is not null;

create table journal_lines (
    id         uuid primary key,
    entry_id   uuid           not null references journal_entries (id),
    line_no    integer        not null check (line_no between 1 and 500),
    account_id uuid           not null references accounts (id),
    debit      numeric(14, 2) not null default 0 check (debit >= 0),
    credit     numeric(14, 2) not null default 0 check (credit >= 0),
    -- Sub-ledger: whose balance this line moves (a store, a customer order, a supplier).
    party_type varchar(10)    check (party_type in ('VENDOR', 'CUSTOMER', 'SUPPLIER')),
    party_id   uuid,
    party_name varchar(150),
    memo       varchar(300),
    unique (entry_id, line_no),
    check ((debit > 0) <> (credit > 0)),
    check ((party_type is null) = (party_id is null))
);

create index ix_journal_lines_account on journal_lines (account_id, entry_id);
create index ix_journal_lines_party on journal_lines (party_type, party_id) where party_id is not null;

-- Manual vouchers wait here until a second person approves them; only then are they posted to the journal.
create table journal_drafts (
    id           uuid primary key,
    entry_date   date         not null,
    reference    varchar(60),
    description  varchar(300) not null,
    lines        jsonb        not null,
    status       varchar(10)  not null check (status in ('PENDING', 'POSTED', 'REJECTED')),
    prepared_by  varchar(100) not null,
    decided_by   varchar(100),
    decided_at   timestamptz,
    decision_note varchar(300),
    entry_id     uuid references journal_entries (id),
    created_at   timestamptz  not null,
    updated_at   timestamptz  not null,
    version      bigint       not null default 0,
    check ((status = 'POSTED') = (entry_id is not null)),
    check (decided_by is null or decided_by <> prepared_by)
);

create index ix_journal_drafts_status on journal_drafts (status, created_at desc);

-- Which account each payment channel lands in (editable: e.g. a second bank account for QR).
create table channel_accounts (
    channel    varchar(30) primary key check (channel in ('ESEWA', 'KHALTI', 'BANK_TRANSFER', 'QR', 'CASH_ON_DELIVERY', 'PAYOUT')),
    account_id uuid        not null references accounts (id),
    updated_at timestamptz not null
);

-- The marketplace's own tax identity and VAT choices; one row.
create table tax_settings (
    id                      integer      primary key check (id = 1),
    business_name           varchar(150) not null,
    business_address        varchar(300) not null,
    pan                     varchar(9)   check (pan ~ '^[0-9]{9}$'),
    vat_registered          boolean      not null,
    vat_rate_bps            integer      not null check (vat_rate_bps between 0 and 5000),
    invoice_prefix          varchar(6)   not null check (invoice_prefix ~ '^[A-Z]{2,6}$'),
    cbms_enabled            boolean      not null default false,
    updated_at              timestamptz  not null,
    updated_by              varchar(100) not null,
    check (not vat_registered or pan is not null)
);

-- ---- IRD documents (docs/architecture/finance-and-accounting.md "IRD tax invoices") ------------------------
-- Tax invoices and credit notes the marketplace issues: commission to stores, delivery to customers. Numbers are
-- gap-free per fiscal year; nothing is deleted, and amounts never change after issue.
create table invoices (
    id                  uuid primary key,
    kind                varchar(12)    not null check (kind in ('TAX_INVOICE', 'INVOICE', 'CREDIT_NOTE')),
    number              varchar(40)    not null unique,
    fiscal_year         varchar(7)     not null,
    issue_date          date           not null,
    issued_at           timestamptz    not null,
    buyer_type          varchar(10)    not null check (buyer_type in ('VENDOR', 'CUSTOMER')),
    buyer_id            uuid           not null,
    buyer_name          varchar(150)   not null,
    buyer_pan           varchar(20),
    buyer_address       varchar(500),
    original_invoice_id uuid references invoices (id),
    reason              varchar(300),
    source_type         varchar(60)    not null,
    source_id           varchar(100)   not null,
    taxable_amount      numeric(14, 2) not null check (taxable_amount >= 0),
    vat_amount          numeric(14, 2) not null check (vat_amount >= 0),
    total               numeric(14, 2) not null check (total = taxable_amount + vat_amount),
    payment_method      varchar(30),
    status              varchar(10)    not null check (status in ('ACTIVE', 'CANCELLED')),
    entered_by          varchar(100)   not null,
    print_count         integer        not null default 0 check (print_count >= 0),
    last_printed_at     timestamptz,
    last_printed_by     varchar(100),
    -- IRD's Central Billing Monitoring System: NOT_REQUIRED while CBMS is off.
    cbms_status         varchar(12)    not null check (cbms_status in ('NOT_REQUIRED', 'PENDING', 'SYNCED', 'FAILED')),
    cbms_attempts       integer        not null default 0,
    cbms_synced_at      timestamptz,
    cbms_error          varchar(300),
    created_at          timestamptz    not null,
    updated_at          timestamptz    not null,
    version             bigint         not null default 0,
    unique (source_type, source_id),
    check ((kind = 'CREDIT_NOTE') = (original_invoice_id is not null and reason is not null))
);

create index ix_invoices_date on invoices (issue_date, number);
create index ix_invoices_buyer on invoices (buyer_type, buyer_id, issue_date desc);
create index ix_invoices_cbms on invoices (cbms_status) where cbms_status in ('PENDING', 'FAILED');

create table invoice_lines (
    invoice_id  uuid           not null references invoices (id),
    line_no     integer        not null check (line_no between 1 and 200),
    description varchar(300)   not null,
    quantity    numeric(12, 3) not null check (quantity > 0),
    rate        numeric(14, 2) not null check (rate >= 0),
    amount      numeric(14, 2) not null check (amount >= 0),
    primary key (invoice_id, line_no)
);

create table suppliers (
    id         uuid primary key,
    name       varchar(150) not null,
    pan        varchar(9)   check (pan ~ '^[0-9]{9}$'),
    vat_registered boolean  not null default false,
    address    varchar(300),
    created_at timestamptz  not null,
    updated_at timestamptz  not null,
    version    bigint       not null default 0,
    check (not vat_registered or pan is not null)
);

create unique index ux_suppliers_pan on suppliers (pan) where pan is not null;

-- TDS rules for payments the marketplace makes (Income Tax Act 2058; rates to be confirmed by the auditor).
create table tds_rules (
    code        varchar(30)  primary key,
    description varchar(150) not null,
    section     varchar(60)  not null,
    rate_bps    integer      not null check (rate_bps between 0 and 5000),
    active      boolean      not null default true,
    updated_at  timestamptz  not null
);

insert into tds_rules (code, description, section, rate_bps, updated_at) values
    ('ECOMMERCE_SELLER', 'Payment by an e-commerce operator to a seller', 's.95A', 100, now()),
    ('SERVICE_VAT', 'Service fee to a VAT-registered supplier', 's.88(1)', 150, now()),
    ('SERVICE_PAN', 'Service fee to a supplier with PAN only', 's.88(1)', 1500, now()),
    ('RENT', 'House or office rent', 's.88(1)', 1000, now()),
    ('COMMISSION', 'Commission', 's.88(1)', 1500, now());

-- Purchases: the Purchase Book. Recorded by one person, paid by another.
create table bills (
    id              uuid primary key,
    supplier_id     uuid           not null references suppliers (id),
    supplier_bill_no varchar(40)   not null,
    bill_date       date           not null,
    expense_account varchar(10)    not null,
    description     varchar(300)   not null,
    taxable_amount  numeric(14, 2) not null check (taxable_amount > 0),
    vat_amount      numeric(14, 2) not null check (vat_amount >= 0),
    total           numeric(14, 2) not null check (total = taxable_amount + vat_amount),
    tds_rule        varchar(30) references tds_rules (code),
    status          varchar(10)    not null check (status in ('UNPAID', 'PAID')),
    recorded_by     varchar(100)   not null,
    paid_by         varchar(100),
    paid_on         date,
    payment_reference varchar(60),
    tds_amount      numeric(14, 2),
    created_at      timestamptz    not null,
    updated_at      timestamptz    not null,
    version         bigint         not null default 0,
    unique (supplier_id, supplier_bill_no),
    check ((status = 'PAID') = (paid_by is not null and paid_on is not null)),
    check (paid_by is null or paid_by <> recorded_by)
);

create index ix_bills_date on bills (bill_date);

-- The TDS register: what was withheld from whom, for the IRD e-TDS return.
create table tds_entries (
    id          uuid primary key,
    source_id   varchar(100)   not null unique,
    payee_type  varchar(10)    not null check (payee_type in ('VENDOR', 'SUPPLIER')),
    payee_id    uuid           not null,
    payee_name  varchar(150),
    payee_pan   varchar(20),
    rule        varchar(30)    not null,
    rate_bps    integer        not null,
    gross       numeric(14, 2) not null check (gross > 0),
    tds         numeric(14, 2) not null check (tds >= 0),
    deducted_on date           not null,
    status      varchar(10)    not null check (status in ('WITHHELD', 'CANCELLED')),
    deposit_id  uuid,
    created_at  timestamptz    not null
);

create index ix_tds_entries_date on tds_entries (deducted_on);

-- VAT and TDS paid to IRD, with the bank voucher (challan) number.
create table tax_deposits (
    id           uuid primary key,
    kind         varchar(3)     not null check (kind in ('VAT', 'TDS')),
    period_id    uuid           not null references periods (id),
    amount       numeric(14, 2) not null check (amount > 0),
    challan      varchar(40)    not null,
    deposited_on date           not null,
    entry_id     uuid           not null references journal_entries (id),
    recorded_by  varchar(100)   not null,
    created_at   timestamptz    not null,
    unique (kind, challan)
);

-- Balanced entries only: checked when the transaction commits, once all of an entry's lines exist.
create function check_entry_balanced() returns trigger
    language plpgsql as
$$
declare
    d numeric;
    c numeric;
    n integer;
begin
    select coalesce(sum(debit), 0), coalesce(sum(credit), 0), count(*) into d, c, n
    from journal_lines where entry_id = new.entry_id;
    if n < 2 or d <> c then
        raise exception 'journal entry % does not balance (debit %, credit %, % lines)', new.entry_id, d, c, n;
    end if;
    return null;
end;
$$;

create constraint trigger trg_journal_lines_balanced
    after insert on journal_lines deferrable initially deferred
    for each row execute function check_entry_balanced();

-- Nothing posts into a closed period.
create function forbid_closed_period() returns trigger
    language plpgsql as
$$
begin
    if exists (select 1 from periods where id = new.period_id and status = 'CLOSED') then
        raise exception 'period % is closed', new.period_id;
    end if;
    return new;
end;
$$;

create trigger trg_journal_entries_open_period
    before insert on journal_entries
    for each row execute function forbid_closed_period();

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

create trigger trg_invoice_lines_append_only
    before update or delete on invoice_lines
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (shared-persistence QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);

create trigger trg_journal_entries_append_only
    before update or delete on journal_entries
    for each statement execute function forbid_append_only_change();

create trigger trg_journal_lines_append_only
    before update or delete on journal_lines
    for each statement execute function forbid_append_only_change();

-- ---- the chart of accounts (docs/architecture/finance-and-accounting.md) ----------------------------------
insert into accounts (id, code, name, type, system, description, created_at, updated_at) values
    (gen_random_uuid(), '1110', 'Cash in hand', 'ASSET', false, null, now(), now()),
    (gen_random_uuid(), '1120', 'Bank accounts', 'ASSET', false, 'Bank transfers, QR (Fonepay) and payouts.', now(), now()),
    (gen_random_uuid(), '1130', 'eSewa wallet', 'ASSET', false, null, now(), now()),
    (gen_random_uuid(), '1131', 'Khalti wallet', 'ASSET', false, null, now(), now()),
    (gen_random_uuid(), '1140', 'Cash with riders (COD in transit)', 'ASSET', false, 'Cash on delivery collected and not yet banked.', now(), now()),
    (gen_random_uuid(), '1310', 'VAT receivable (input VAT)', 'ASSET', true, null, now(), now()),
    (gen_random_uuid(), '1320', 'Advance tax and TDS deducted by others', 'ASSET', false, null, now(), now()),
    (gen_random_uuid(), '2110', 'Store payables', 'LIABILITY', true, 'What the marketplace owes stores (guide 12.7: equals the sum of store balances).', now(), now()),
    (gen_random_uuid(), '2120', 'Customer advances and refunds due', 'LIABILITY', true, 'Money held for customers: paid before delivery, or a refund due.', now(), now()),
    (gen_random_uuid(), '2130', 'Accounts payable (suppliers)', 'LIABILITY', true, null, now(), now()),
    (gen_random_uuid(), '2210', 'VAT payable (output VAT)', 'LIABILITY', true, null, now(), now()),
    (gen_random_uuid(), '2220', 'TDS payable', 'LIABILITY', true, null, now(), now()),
    (gen_random_uuid(), '3110', 'Share capital', 'EQUITY', false, null, now(), now()),
    (gen_random_uuid(), '3210', 'Retained earnings', 'EQUITY', true, null, now(), now()),
    (gen_random_uuid(), '4110', 'Commission income', 'INCOME', true, null, now(), now()),
    (gen_random_uuid(), '4120', 'Delivery income', 'INCOME', true, null, now(), now()),
    (gen_random_uuid(), '4190', 'Other income', 'INCOME', false, null, now(), now()),
    (gen_random_uuid(), '5110', 'Promotion expense (marketplace coupons)', 'EXPENSE', true, null, now(), now()),
    (gen_random_uuid(), '5120', 'Delivery and courier expense', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5130', 'Payment gateway charges', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5140', 'Bank charges', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5210', 'Salaries and wages', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5220', 'Rent', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5230', 'Hosting, software and SMS', 'EXPENSE', false, null, now(), now()),
    (gen_random_uuid(), '5290', 'Other operating expenses', 'EXPENSE', false, null, now(), now());

insert into channel_accounts (channel, account_id, updated_at)
select c.channel, a.id, now()
from (values ('ESEWA', '1130'), ('KHALTI', '1131'), ('BANK_TRANSFER', '1120'), ('QR', '1120'),
             ('CASH_ON_DELIVERY', '1140'), ('PAYOUT', '1120')) as c (channel, code)
         join accounts a on a.code = c.code;

-- Not VAT-registered until the marketplace enters its PAN in Accounting → Tax settings.
insert into tax_settings (id, business_name, business_address, pan, vat_registered, vat_rate_bps,
                          invoice_prefix, updated_at, updated_by)
values (1, 'Marketplace', 'Nepal', null, false, 1300, 'INV', now(), 'system');
