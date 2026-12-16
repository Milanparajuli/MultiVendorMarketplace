--liquibase formatted sql

--changeset mvm:catalog-tenant-005 splitStatements:false
-- Brands the marketplace lists (admin-managed). A product may name one; customers filter and browse by brand.
create table brands (
    id         uuid primary key,
    name       varchar(80)  not null,
    slug       varchar(100) not null unique,
    logo_url   varchar(500),
    featured   boolean      not null default false,
    active     boolean      not null default true,
    created_at timestamptz  not null,
    updated_at timestamptz  not null,
    version    bigint       not null default 0
);

create unique index ux_brands_name on brands (lower(name));

alter table products add column brand_id uuid references brands (id);
create index ix_products_brand on products (brand_id) where brand_id is not null;
