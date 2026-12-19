--liquibase formatted sql

--changeset payment-service:006-refunds-due
-- A refund the marketplace owes appears by itself as DUE; whoever sends the money records it (REQUESTED) and a
-- second person approves. paid_from: where the money was sent from, when it is not the way it came in.
alter table refunds alter column provider_reference drop not null;
alter table refunds alter column requested_by drop not null;
alter table refunds add column order_number varchar(24);
alter table refunds add column paid_from varchar(30) check (paid_from in ('ESEWA', 'KHALTI', 'BANK_TRANSFER', 'QR'));
alter table refunds add column automatic boolean not null default false;
alter table refunds drop constraint refunds_status_check;
alter table refunds add constraint refunds_status_check check (status in ('DUE', 'REQUESTED', 'APPROVED', 'REJECTED'));
alter table refunds drop constraint ck_refunds_decided;
alter table refunds add constraint ck_refunds_decided check ((status in ('DUE', 'REQUESTED')) = (decided_at is null));
alter table refunds add constraint ck_refunds_recorded check (status = 'DUE' or (provider_reference is not null and requested_by is not null));
create index ix_refunds_due on refunds (created_at) where status = 'DUE';
