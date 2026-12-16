--liquibase formatted sql

--changeset mvm:order-tenant-008 splitStatements:false
-- First-order coupons: only for a customer with no earlier order still standing (cancelled orders do not count).
-- Automatic offers: applied at checkout without a code; when several fit, the customer gets the largest. A code the
-- customer types replaces the automatic offer (one discount per order).
alter table coupons add column first_order_only boolean not null default false,
                    add column automatic        boolean not null default false;

create index ix_coupons_automatic on coupons (ends_at) where automatic and active;
create index ix_customer_orders_customer_status on customer_orders (customer_id, status);
