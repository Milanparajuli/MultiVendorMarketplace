--liquibase formatted sql

--changeset mvm:catalog-tenant-001 splitStatements:false
-- catalog-service: per-marketplace tables. Runs once in every tenant schema (t_<id>), with only that schema on the
-- search path: name objects from extensions with their schema (public.gin_trgm_ops).
-- Categories decide commission and return rules (guide 4.2, 2.2). At most three levels deep.
create table categories (
    id                  uuid primary key,
    parent_id           uuid references categories (id),
    name                varchar(80)  not null,
    slug                varchar(100) not null unique,
    path                varchar(320) not null unique,
    depth               smallint     not null check (depth between 1 and 3),
    commission_rate_bps integer      not null check (commission_rate_bps between 0 and 5000),
    return_window_days  integer      not null check (return_window_days between 0 and 90),
    active              boolean      not null default true,
    created_at          timestamptz  not null,
    updated_at          timestamptz  not null,
    version             bigint       not null default 0
);

create unique index ux_categories_sibling_name
    on categories (coalesce(parent_id, '00000000-0000-0000-0000-000000000000'::uuid), lower(name));
create index ix_categories_path on categories (path text_pattern_ops);

-- Words that may not appear in listings (guide 4.5: "a clear list of prohibited items").
create table prohibited_terms (
    id         uuid primary key,
    term       varchar(60)  not null,
    created_by uuid         not null,
    created_at timestamptz  not null,
    updated_at timestamptz  not null,
    version    bigint       not null default 0
);

create unique index ux_prohibited_terms_term on prohibited_terms (lower(term));

-- The newest vendor snapshot received from vendor-service (event vendor.updated). Products of vendors that
-- are not ACTIVE are never shown or sold.
create table vendor_states (
    vendor_id    uuid primary key,
    status       varchar(20)  not null,
    slug         varchar(80),
    display_name varchar(120),
    as_of        timestamptz  not null
);

create table products (
    id               uuid primary key,
    vendor_id        uuid          not null,
    category_id      uuid          not null references categories (id),
    title            varchar(150)  not null,
    slug             varchar(180)  not null unique,
    description      varchar(5000) not null,
    status           varchar(20)   not null
        check (status in ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'REJECTED', 'HIDDEN', 'REMOVED')),
    min_price        numeric(12, 2),
    max_price        numeric(12, 2),
    rejection_reason varchar(500),
    submitted_at     timestamptz,
    reviewed_at      timestamptz,
    reviewed_by      uuid,
    published_at     timestamptz,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    version          bigint        not null default 0
);

create index ix_products_vendor on products (vendor_id, updated_at desc, id desc);
create index ix_products_moderation on products (submitted_at, id) where status = 'PENDING_APPROVAL';
create index ix_products_public_newest on products (published_at desc, id desc) where status = 'ACTIVE';
create index ix_products_public_price on products (min_price, id) where status = 'ACTIVE';
create index ix_products_category on products (category_id) where status = 'ACTIVE';
create index ix_products_title_trgm on products using gin (lower(title) public.gin_trgm_ops);

create table product_images (
    product_id uuid         not null references products (id) on delete cascade,
    position   integer      not null,
    url        varchar(500) not null,
    primary key (product_id, position)
);

create table product_specifications (
    product_id uuid         not null references products (id) on delete cascade,
    position   integer      not null,
    name       varchar(60)  not null,
    value      varchar(200) not null,
    primary key (product_id, position)
);

-- Each variation has its own SKU, unique within the vendor (guide 4.5: "no unique SKUs").
create table product_variants (
    id               uuid primary key,
    product_id       uuid          not null references products (id) on delete cascade,
    vendor_id        uuid          not null,
    sku              varchar(64)   not null,
    name             varchar(80)   not null,
    price            numeric(12, 2) not null check (price > 0),
    active           boolean       not null default true,
    -- Maintained from inventory-service events only (inventory.availability-changed).
    in_stock         boolean       not null default false,
    stock_as_of      timestamptz,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    version          bigint        not null default 0,
    unique (vendor_id, sku)
);

create index ix_product_variants_product on product_variants (product_id);

create table product_status_history (
    id          uuid primary key,
    product_id  uuid         not null references products (id) on delete cascade,
    from_status varchar(20),
    to_status   varchar(20)  not null,
    reason      varchar(500),
    actor       varchar(100) not null,
    created_at  timestamptz  not null
);

create index ix_product_status_history_product on product_status_history (product_id, created_at);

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

-- Status history may only be deleted together with its (draft) product, never changed.
create trigger trg_product_status_history_append_only
    before update on product_status_history
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
