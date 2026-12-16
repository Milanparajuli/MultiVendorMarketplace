--liquibase formatted sql

--changeset mvm:order-tenant-006 splitStatements:false
-- Abandoned-cart reminders: at most one per state of a customer's cart (cart_changed_at: the newest cart change it
-- was about). A cart changed again later can be reminded about again.
create table cart_reminders (
    customer_id     uuid           not null primary key,
    cart_changed_at timestamptz    not null,
    items           integer        not null,
    subtotal        numeric(12, 2) not null,
    sent_at         timestamptz    not null
);
