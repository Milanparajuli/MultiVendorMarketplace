--liquibase formatted sql

--changeset mvm:communication-tenant-007 splitStatements:false
-- The marketplace's choice of who hears about low stock. One row at most; without it stores are told and
-- administrators are not.
create table low_stock_alerts (
    id            boolean primary key default true check (id),
    notify_stores boolean not null,
    email_admins  boolean not null
);
