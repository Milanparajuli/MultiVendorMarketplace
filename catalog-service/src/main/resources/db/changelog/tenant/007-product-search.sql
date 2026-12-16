--liquibase formatted sql

--changeset mvm:catalog-tenant-007 splitStatements:false
-- Full-text search: the title weighs most, the description least. 'english' folds plurals (phones -> phone);
-- Nepali words are kept as typed. Typos are caught by trigram similarity on the title (ix_products_title_trgm).
alter table products add column search_document tsvector generated always as (
    setweight(to_tsvector('english', title), 'A') || setweight(to_tsvector('english', description), 'C')) stored;

create index ix_products_search on products using gin (search_document);
create index ix_brands_name_trgm on brands using gin (lower(name) public.gin_trgm_ops);
create index ix_categories_name_trgm on categories using gin (lower(name) public.gin_trgm_ops);
