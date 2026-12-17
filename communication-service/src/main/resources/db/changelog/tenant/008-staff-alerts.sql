--liquibase formatted sql

--changeset mvm:communication-tenant-008 splitStatements:false
-- What the marketplace's staff are told, per kind of notification. No row means the default (NotificationKind).
create table staff_alerts (
    kind    varchar(40) primary key,
    enabled boolean not null,
    email   boolean not null
);

insert into staff_alerts (kind, enabled, email)
select 'LOW_STOCK_ADMIN', true, true from low_stock_alerts where email_admins;

-- email_admins is now the LOW_STOCK_ADMIN row above; the column stays until no instance writes it.
alter table low_stock_alerts alter column email_admins set default false;
