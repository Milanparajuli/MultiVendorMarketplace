--liquibase formatted sql

--changeset mvm:order-tenant-009 splitStatements:false
-- Addresses are soft-deleted: hidden from the customer and from checkout, kept for the record. Orders copy the
-- address they were placed with, so nothing points at a removed row.
alter table addresses add column deleted_at timestamptz;
drop index ux_addresses_default;
create unique index ux_addresses_default on addresses (customer_id) where is_default and deleted_at is null;
