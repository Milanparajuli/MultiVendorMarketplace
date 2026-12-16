--liquibase formatted sql

--changeset mvm:catalog-tenant-002 splitStatements:false
-- Commission rules: rates for one store, one category, a store in one category, or the whole marketplace, optionally
-- for a limited time. At checkout the most specific rule in force wins (store and category, then store, then
-- category, then marketplace); with none, the category's own rate applies. The order freezes the rate it got.
create table commission_rules (
    id          uuid primary key,
    vendor_id   uuid,
    category_id uuid          references categories (id),
    rate_bps    integer       not null check (rate_bps between 0 and 5000),
    starts_at   timestamptz   not null,
    ends_at     timestamptz,
    note        varchar(300),
    created_by  varchar(64)   not null,
    created_at  timestamptz   not null,
    ended_by    varchar(64),
    constraint ck_commission_rules_period check (ends_at is null or ends_at > starts_at)
);

create index ix_commission_rules_vendor on commission_rules (vendor_id, category_id);
create index ix_commission_rules_category on commission_rules (category_id) where vendor_id is null;
