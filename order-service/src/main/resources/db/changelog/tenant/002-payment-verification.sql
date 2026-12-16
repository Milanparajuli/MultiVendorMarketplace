--liquibase formatted sql

--changeset mvm:order-tenant-002 splitStatements:false
-- A customer reported a bank transfer or QR payment: the payment deadline was extended once, from this time,
-- so the order and its stock wait for staff to verify it.
alter table customer_orders add column payment_verification_requested_at timestamptz;
alter table customer_orders add constraint ck_customer_orders_verification
    check (payment_verification_requested_at is null or payment_due_at is not null);
