--liquibase formatted sql

--changeset mvm:catalog-tenant-003 splitStatements:false
-- Who received which product, from order-service's delivery events: only they may review it.
create table purchases (
    customer_id     uuid        not null,
    product_id      uuid        not null,
    vendor_order_id uuid        not null,
    -- As shown on a review: first name and initial of the delivery's recipient, e.g. "Sita S.".
    reviewer_name   varchar(60) not null,
    delivered_at    timestamptz not null,
    primary key (customer_id, product_id, vendor_order_id)
);

create table product_reviews (
    id            uuid primary key,
    product_id    uuid          not null references products (id) on delete cascade,
    vendor_id     uuid          not null,
    customer_id   uuid          not null,
    reviewer_name varchar(60)   not null,
    rating        smallint      not null check (rating between 1 and 5),
    title         varchar(120),
    body          varchar(2000),
    -- HIDDEN: taken down by the marketplace's staff; not shown and not counted in the rating.
    status        varchar(10)   not null check (status in ('VISIBLE', 'HIDDEN')),
    hidden_reason varchar(300),
    hidden_by     uuid,
    reply         varchar(1000),
    replied_at    timestamptz,
    created_at    timestamptz   not null,
    updated_at    timestamptz   not null,
    unique (customer_id, product_id),
    check ((status = 'HIDDEN') = (hidden_reason is not null)),
    check ((reply is null) = (replied_at is null))
);

create index ix_reviews_product on product_reviews (product_id, created_at desc, id desc) where status = 'VISIBLE';
create index ix_reviews_vendor on product_reviews (vendor_id, created_at desc, id desc);
create index ix_reviews_recent on product_reviews (created_at desc, id desc);

-- Kept up to date from visible reviews, so the shop window can show ratings without counting.
alter table products add column rating_count integer not null default 0 check (rating_count >= 0),
                     add column rating_sum   integer not null default 0 check (rating_sum >= 0);

create table wishlist_items (
    customer_id uuid        not null,
    product_id  uuid        not null references products (id) on delete cascade,
    added_at    timestamptz not null,
    primary key (customer_id, product_id)
);

create index ix_wishlist_customer on wishlist_items (customer_id, added_at desc);
