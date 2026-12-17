--liquibase formatted sql

--changeset mvm:order-tenant-010 splitStatements:false
-- Festival discounts: a coupon that takes a percentage or rupees off every unit by itself, shown as a lower price on
-- the storefront. category_paths (comma-separated, e.g. "electronics,home/kitchen") limits it to those categories and
-- what is under them; null means every product. The marketplace pays, so stores earn on the full price.
alter table coupons add column every_item     boolean not null default false,
                    add column category_paths varchar(4000),
                    add constraint ck_coupons_categories check (every_item or category_paths is null);
