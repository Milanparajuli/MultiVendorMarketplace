--liquibase formatted sql

--changeset mvm:vendor-tenant-001 splitStatements:false
-- vendor-service: per-marketplace tables. Runs once in every tenant schema (t_<id>), with only that schema on the
-- search path: name objects from extensions with their schema (public.gin_trgm_ops).
create table vendors (
    id                  uuid primary key,
    owner_user_id       uuid         not null,
    business_name       varchar(150) not null,
    slug                varchar(80)  not null,
    owner_name          varchar(120) not null,
    contact_email       varchar(254) not null,
    contact_phone       varchar(16)  not null,
    business_address    varchar(500) not null,
    pickup_address      varchar(500) not null,
    registration_number varchar(60)  not null,
    tax_number          varchar(60),
    status              varchar(20)  not null,
    status_reason       varchar(1000),
    submitted_at        timestamptz  not null,
    reviewed_by         uuid,
    reviewed_at         timestamptz,
    display_name        varchar(150) not null,
    logo_url            varchar(500),
    description         varchar(4000),
    return_policy       varchar(4000),
    support_email       varchar(254),
    support_phone       varchar(16),
    created_at          timestamptz  not null,
    updated_at          timestamptz  not null,
    version             bigint       not null,
    constraint ck_vendors_status check (status in ('PENDING_REVIEW', 'NEEDS_INFO', 'REJECTED', 'ACTIVE', 'SUSPENDED', 'TERMINATED'))
);

create unique index ux_vendors_slug on vendors (slug);
-- One open application or live store per owner; a rejected or terminated vendor does not block a new application.
create unique index ux_vendors_owner_live on vendors (owner_user_id) where status not in ('REJECTED', 'TERMINATED');
create index ix_vendors_status on vendors (status, submitted_at);
-- Keyset pagination of the public store list: newest first.
create index ix_vendors_active_created on vendors (created_at desc, id desc) where status = 'ACTIVE';
create index ix_vendors_business_name_trgm on vendors using gin (business_name public.gin_trgm_ops);
create index ix_vendors_display_name_trgm on vendors using gin (display_name public.gin_trgm_ops);
create index ix_vendors_contact_email_trgm on vendors using gin (contact_email public.gin_trgm_ops);

create table vendor_categories (
    vendor_id     uuid        not null references vendors (id) on delete cascade,
    category_code varchar(60) not null,
    primary key (vendor_id, category_code)
);

create table vendor_status_history (
    id          uuid primary key,
    vendor_id   uuid          not null references vendors (id),
    from_status varchar(20),
    to_status   varchar(20)   not null,
    reason      varchar(1000),
    actor       varchar(100)  not null,
    occurred_at timestamptz   not null
);

create index ix_vendor_status_history_vendor on vendor_status_history (vendor_id, occurred_at);

create table vendor_agreement_acceptances (
    id                uuid primary key,
    vendor_id         uuid         not null references vendors (id),
    agreement_version varchar(40)  not null,
    accepted_by       uuid         not null,
    accepted_at       timestamptz  not null,
    accepted_ip       varchar(45)
);

create unique index ux_vendor_agreement_version on vendor_agreement_acceptances (vendor_id, agreement_version);

create table vendor_members (
    id         uuid primary key,
    vendor_id  uuid        not null references vendors (id),
    user_id    uuid        not null,
    -- Snapshot of the account email when the member was added, for display only; auth-service is the source of truth.
    user_email varchar(254) not null,
    role       varchar(20) not null,
    status     varchar(20) not null,
    added_by   varchar(100) not null,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null,
    constraint ck_vendor_members_role check (role in ('OWNER', 'STAFF')),
    constraint ck_vendor_members_status check (status in ('ACTIVE', 'REMOVED'))
);

create unique index ux_vendor_members_active on vendor_members (vendor_id, user_id) where status = 'ACTIVE';
create index ix_vendor_members_user on vendor_members (user_id) where status = 'ACTIVE';

create table vendor_member_permissions (
    member_id  uuid        not null references vendor_members (id) on delete cascade,
    permission varchar(40) not null,
    primary key (member_id, permission)
);

create table vendor_payout_accounts (
    id                       uuid primary key,
    vendor_id                uuid         not null references vendors (id),
    method                   varchar(20)  not null,
    account_name             varchar(150) not null,
    account_number_encrypted varchar(512) not null,
    account_number_last4     varchar(4)   not null,
    bank_name                varchar(150),
    bank_branch              varchar(150),
    status                   varchar(30)  not null,
    submitted_by             uuid         not null,
    reviewed_by              uuid,
    reviewed_at              timestamptz,
    rejection_reason         varchar(1000),
    created_at               timestamptz  not null,
    updated_at               timestamptz  not null,
    version                  bigint       not null,
    constraint ck_payout_method check (method in ('BANK_TRANSFER', 'ESEWA', 'KHALTI')),
    constraint ck_payout_status check (status in ('PENDING_VERIFICATION', 'VERIFIED', 'REJECTED', 'SUPERSEDED')),
    constraint ck_payout_bank_name check (method <> 'BANK_TRANSFER' or bank_name is not null)
);

-- At most one verified (in use) and one pending account per vendor.
create unique index ux_payout_verified on vendor_payout_accounts (vendor_id) where status = 'VERIFIED';
create unique index ux_payout_pending on vendor_payout_accounts (vendor_id) where status = 'PENDING_VERIFICATION';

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

-- History tables are append-only as well.
create trigger trg_vendor_status_history_append_only
    before update or delete on vendor_status_history
    for each statement execute function forbid_append_only_change();
create trigger trg_vendor_agreement_append_only
    before update or delete on vendor_agreement_acceptances
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
