--liquibase formatted sql

--changeset mvm:catalog-tenant-008 splitStatements:false
-- Soft delete: what a customer or store removes is hidden, not erased, so nothing that points at it breaks.
-- Reviews: DELETED by their writer (not shown, not counted in the rating; writing again brings it back).
alter table product_reviews drop constraint product_reviews_status_check;
alter table product_reviews add constraint product_reviews_status_check check (status in ('VISIBLE', 'HIDDEN', 'DELETED'));
alter table product_reviews add column deleted_at timestamptz;

-- Questions withdrawn by the asker.
alter table product_questions add column deleted_at timestamptz;
drop index ix_product_questions_product;
create index ix_product_questions_product on product_questions (product_id, created_at desc) where not hidden and deleted_at is null;

-- Draft products deleted by their store, with their variants. Slugs and SKUs of deleted ones can be used again.
alter table products add column deleted_at timestamptz;
alter table product_variants add column deleted_at timestamptz;
alter table products drop constraint products_slug_key;
create unique index ux_products_slug on products (slug) where deleted_at is null;
alter table product_variants drop constraint product_variants_vendor_id_sku_key;
create unique index ux_product_variants_sku on product_variants (vendor_id, sku) where deleted_at is null;

-- Commission rules and prohibited terms removed by staff.
alter table commission_rules add column deleted_at timestamptz;
alter table prohibited_terms add column deleted_at timestamptz;
drop index ux_prohibited_terms_term;
create unique index ux_prohibited_terms_term on prohibited_terms (lower(term)) where deleted_at is null;
drop index ux_products_vendor_sku;
create unique index ux_products_vendor_sku on products (vendor_id, sku) where sku is not null and deleted_at is null;
