--liquibase formatted sql

--changeset mvm:finance-tenant-004 splitStatements:false
-- The days the marketplace pays its stores, set by its admin. Nothing is paid automatically: on a payout day the
-- stores owed money show as due (and overdue until paid). One row.
create table payout_schedule (
    id         smallint     primary key default 1 check (id = 1),
    frequency  varchar(10)  not null check (frequency in ('WEEKLY', 'MONTHLY')),
    -- WEEKLY: ISO weekdays, 1 Monday .. 7 Sunday.
    weekdays   smallint[]   not null default '{}' check (weekdays <@ array[1, 2, 3, 4, 5, 6, 7]::smallint[]),
    -- MONTHLY: dates of the month; a date past the month's end means its last day (31 = month end).
    month_days smallint[]   not null default '{}' check (month_days <@ '{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,28,29,30,31}'::smallint[]),
    updated_by varchar(100) not null,
    updated_at timestamptz  not null,
    check ((frequency = 'WEEKLY') = (cardinality(weekdays) > 0)),
    check ((frequency = 'MONTHLY') = (cardinality(month_days) > 0))
);
