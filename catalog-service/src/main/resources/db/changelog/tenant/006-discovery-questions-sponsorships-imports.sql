--liquibase formatted sql

--changeset mvm:catalog-tenant-006 splitStatements:false
-- ---- Questions and answers on products -----------------------------------------------------------------------
-- A signed-in customer asks; the product's store answers (once; it may edit the answer). Moderators can hide either.
create table product_questions (
    id            uuid primary key,
    product_id    uuid          not null references products (id) on delete cascade,
    vendor_id     uuid          not null,
    customer_id   uuid          not null,
    asker_name    varchar(100)  not null,
    question      varchar(500)  not null,
    answer        varchar(1000),
    answered_by   varchar(100),
    answered_at   timestamptz,
    hidden        boolean       not null default false,
    hidden_reason varchar(300),
    created_at    timestamptz   not null
);

create index ix_product_questions_product on product_questions (product_id, created_at desc) where not hidden;
create index ix_product_questions_vendor_open on product_questions (vendor_id, created_at) where answer is null and not hidden;

-- ---- What shoppers look at (recently viewed, "also viewed", trending) ------------------------------------------
-- One row per visitor, product and day. visitor: the customer id when signed in, otherwise the browser's random id.
create table product_views (
    visitor        varchar(64) not null,
    customer_id    uuid,
    product_id     uuid        not null references products (id) on delete cascade,
    viewed_on      date        not null,
    views          integer     not null default 1 check (views > 0),
    last_viewed_at timestamptz not null,
    primary key (visitor, product_id, viewed_on)
);

create index ix_product_views_customer on product_views (customer_id, last_viewed_at desc) where customer_id is not null;
create index ix_product_views_day on product_views (viewed_on);

-- ---- Recommendation model, rebuilt by the job catalog.recommendations ---------------------------------------------
-- Item-to-item similarity: BOUGHT (bought by the same customers), VIEWED (viewed by the same visitors on one day).
-- score: cosine similarity of the two products' buyer (viewer) sets; support: how many shared buyers (viewers).
create table product_similarity (
    product_id uuid             not null,
    kind       varchar(6)       not null check (kind in ('BOUGHT', 'VIEWED')),
    other_id   uuid             not null,
    score      double precision not null,
    support    integer          not null,
    primary key (product_id, kind, other_id)
);

create index ix_product_similarity_rank on product_similarity (product_id, kind, score desc);

-- How much a product is wanted now: recent views and purchases (newer count more) and wishlists.
create table product_popularity (
    product_id     uuid primary key,
    score          double precision not null,
    views_30d      integer          not null,
    purchases_90d  integer          not null,
    computed_at    timestamptz      not null
);

create index ix_product_popularity_score on product_popularity (score desc);

-- ---- Back-in-stock alerts ----------------------------------------------------------------------------------------
create table stock_alerts (
    customer_id uuid        not null,
    variant_id  uuid        not null,
    product_id  uuid        not null references products (id) on delete cascade,
    created_at  timestamptz not null,
    notified_at timestamptz,
    primary key (customer_id, variant_id)
);

create index ix_stock_alerts_waiting on stock_alerts (variant_id) where notified_at is null;

-- ---- Sponsored products ----------------------------------------------------------------------------------------
-- The marketplace's price list for sponsored placements (one row). Fees are charged to the store's next settlement.
create table sponsorship_settings (
    id           integer primary key check (id = 1),
    enabled      boolean        not null,
    daily_rate   numeric(12, 2) not null check (daily_rate >= 0),
    vat_rate_bps integer        not null check (vat_rate_bps between 0 and 5000),
    max_slots    integer        not null check (max_slots between 1 and 12),
    updated_by   varchar(100)   not null,
    updated_at   timestamptz    not null
);

insert into sponsorship_settings (id, enabled, daily_rate, vat_rate_bps, max_slots, updated_by, updated_at)
values (1, true, 150.00, 1300, 4, 'system', now());

create table sponsorships (
    id            uuid primary key,
    vendor_id     uuid           not null,
    vendor_name   varchar(200)   not null,
    product_id    uuid           not null references products (id) on delete cascade,
    days          integer        not null check (days between 1 and 30),
    daily_rate    numeric(12, 2) not null,
    fee           numeric(12, 2) not null,
    vat           numeric(12, 2) not null,
    status        varchar(10)    not null check (status in ('REQUESTED', 'APPROVED', 'REJECTED', 'CANCELLED')),
    starts_at     timestamptz,
    ends_at       timestamptz,
    reason        varchar(300),
    requested_by  varchar(100)   not null,
    decided_by    varchar(100),
    decided_at    timestamptz,
    impressions   bigint         not null default 0,
    clicks        bigint         not null default 0,
    created_at    timestamptz    not null,
    updated_at    timestamptz    not null
);

create index ix_sponsorships_live on sponsorships (starts_at, ends_at) where status = 'APPROVED';
create index ix_sponsorships_vendor on sponsorships (vendor_id, created_at desc);
create index ix_sponsorships_requested on sponsorships (created_at) where status = 'REQUESTED';

-- ---- Bulk product imports --------------------------------------------------------------------------------------
create table product_imports (
    id          uuid primary key,
    vendor_id   uuid         not null,
    file_name   varchar(200) not null,
    rows_read   integer      not null,
    products    integer      not null,
    created     integer      not null,
    stock_lines integer      not null,
    submitted   boolean      not null,
    created_by  varchar(100) not null,
    created_at  timestamptz  not null
);

create index ix_product_imports_vendor on product_imports (vendor_id, created_at desc);
