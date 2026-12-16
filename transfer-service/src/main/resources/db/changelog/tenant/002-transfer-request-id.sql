--liquibase formatted sql

--changeset mvm:transfer-tenant-002 splitStatements:false
-- The client's id for one "create transfer" action: sending it again (a double click, a retried request) returns the
-- transfer it created instead of a second one. Null only for transfers created before this column existed.
alter table transfers add column request_id uuid;

create unique index ux_transfers_request on transfers (vendor_id, request_id) where request_id is not null;
