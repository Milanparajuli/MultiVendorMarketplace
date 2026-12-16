--liquibase formatted sql

--changeset mvm:order-tenant-004 splitStatements:false
-- Order numbers by Nepal's fiscal year (Shrawan to Ashadh): 2083/84-000001, restarting each fiscal year.
-- Orders placed before this keep their HB-1001 style numbers; customer_order_number_seq is no longer used.
create table order_number_sequences (
    fiscal_year varchar(7) primary key check (fiscal_year ~ '^[0-9]{4}/[0-9]{2}$'),
    next_value  bigint     not null check (next_value > 1)
);
