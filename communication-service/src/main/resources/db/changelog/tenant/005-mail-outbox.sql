--liquibase formatted sql

--changeset mvm:communication-tenant-005 splitStatements:false
-- One-time codes and invitations wait here to be emailed, so no request waits for the mail server. The whole message
-- is encrypted (it holds a code or a secret link) and the row is deleted once sent or out of date.
create table mail_outbox (
    id         uuid        primary key,
    sealed     text        not null,
    expires_at timestamptz not null,
    created_at timestamptz not null
);

alter table work_items drop constraint work_items_task_check;
alter table work_items add constraint work_items_task_check check (task in ('EXPAND', 'SEND', 'MAIL'));
