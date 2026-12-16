--liquibase formatted sql

--changeset mvm:finance-tenant-002 splitStatements:false
-- Sponsored listings: the fee is deducted from the store's settlement like a commission (VAT charged on it).
alter table adjustments drop constraint adjustments_kind_check;
alter table adjustments add constraint adjustments_kind_check check (kind in ('RETURN', 'PENALTY', 'CORRECTION', 'ADVERTISING'));
