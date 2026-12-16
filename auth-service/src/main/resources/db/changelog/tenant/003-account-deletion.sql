--liquibase formatted sql

--changeset mvm:auth-tenant-003 splitStatements:false
-- A customer may close their account (Nepal Privacy Act 2075). The row stays, so orders, invoices and reviews keep
-- pointing at someone, but who it was is erased: email and name are replaced and the phone number removed.
alter table users add column deleted_at timestamptz;
alter table users drop constraint ck_users_status;
alter table users add constraint ck_users_status check (status in ('ACTIVE', 'DISABLED', 'DELETED'));
alter table users add constraint ck_users_deleted check ((status = 'DELETED') = (deleted_at is not null));
