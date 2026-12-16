--liquibase formatted sql

--changeset mvm:finance-tenant-003 splitStatements:false
-- How the customer paid the order a store part belongs to (CASH_ON_DELIVERY, ESEWA, KHALTI, QR, BANK_TRANSFER),
-- so finance sees which store money is still cash with couriers. Null for parts placed before it was recorded.
alter table earnings add column payment_method varchar(20);

create index ix_earnings_vendor_unpaid on earnings (vendor_id, delivered_at) where stage in ('DELIVERED', 'IN_SETTLEMENT');
create index ix_payouts_vendor_paid on payouts (vendor_id, paid_on desc) where status = 'PAID';
