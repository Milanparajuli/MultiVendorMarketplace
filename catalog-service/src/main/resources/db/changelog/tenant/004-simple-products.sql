--liquibase formatted sql

--changeset mvm:catalog-tenant-004 splitStatements:false
-- A product is either sold in variants (product_variants) or as one simple item that carries its own SKU and price.
-- A simple product's id is also its item id in carts, orders and stock, where a variant id would otherwise be.
alter table products add column has_variants boolean       not null default true,
                     add column sku          varchar(64),
                     add column price        numeric(12, 2) check (price is null or price > 0),
                     add column in_stock     boolean       not null default false,
                     add column stock_as_of  timestamptz,
                     add constraint ck_products_simple_item
                         check (has_variants = (sku is null) and has_variants = (price is null));

create unique index ux_products_vendor_sku on products (vendor_id, sku) where sku is not null;
