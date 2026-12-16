--liquibase formatted sql

--changeset mvm:order-tenant-005 splitStatements:false
-- For reports: the product's category when it was ordered (sales by category), and a flag on a store's part bought by
-- one of that store's own members (guide 15.3: a vendor buying its own products to inflate sales or reviews).
alter table order_items add column category_id uuid;
alter table vendor_orders add column self_purchase boolean not null default false;
create index ix_vendor_orders_created on vendor_orders (created_at);
create index ix_order_items_category on order_items (category_id) where category_id is not null;
