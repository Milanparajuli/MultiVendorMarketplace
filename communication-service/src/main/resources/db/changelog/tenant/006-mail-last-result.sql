--liquibase formatted sql

--changeset mvm:communication-tenant-006 splitStatements:false
-- What happened to the last email, shown to administrators on the email settings page (no request waits to find out).
alter table mail_settings add column last_sent_at timestamptz;
alter table mail_settings add column last_error varchar(300);
