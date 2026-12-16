--liquibase formatted sql

--changeset mvm:payment-tenant-002 splitStatements:false
-- Payments that do not go through a provider's API: bank transfers and QR payments the customer reports, and
-- cash collected on delivery that staff record. None counts until a second person verifies it.

-- What customers are told: where to transfer, which QR to scan. Shown to customers, so not secret; audited.
create table payment_instructions (
    method         varchar(20)  primary key check (method in ('BANK_TRANSFER', 'QR')),
    account_name   varchar(100) not null,
    bank_name      varchar(100),
    account_number varchar(40),
    branch         varchar(100),
    qr_image_url   varchar(500),
    note           varchar(500),
    updated_by     uuid         not null,
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        bigint       not null,
    constraint ck_payment_instructions_bank check (method <> 'BANK_TRANSFER' or (bank_name is not null and account_number is not null)),
    constraint ck_payment_instructions_qr check (method <> 'QR' or qr_image_url is not null),
    constraint ck_payment_instructions_https check (qr_image_url is null or qr_image_url like 'https://%')
);

create table manual_payments (
    id                uuid primary key,
    order_id          uuid          not null,
    order_number      varchar(40)   not null,
    customer_id       uuid          not null,
    method            varchar(20)   not null check (method in ('BANK_TRANSFER', 'QR', 'CASH_ON_DELIVERY')),
    claimed_amount    numeric(12,2) not null check (claimed_amount > 0),
    -- As entered (bank reference, Fonepay trace id, cash receipt number) and normalised for the duplicate check.
    reference         varchar(100)  not null,
    reference_key     varchar(100)  not null,
    paid_at           timestamptz   not null,
    payer_name        varchar(100),
    proof_url         varchar(500)  check (proof_url is null or proof_url like 'https://%'),
    note              varchar(300),
    status            varchar(12)   not null check (status in ('SUBMITTED', 'VERIFIED', 'REJECTED')),
    recorded_by       uuid          not null,
    recorded_by_staff boolean       not null,
    verified_amount   numeric(12,2) check (verified_amount > 0),
    decided_by        uuid,
    decision_note     varchar(300),
    decided_at        timestamptz,
    created_at        timestamptz   not null,
    updated_at        timestamptz   not null,
    version           bigint        not null,
    constraint ck_manual_payments_verified check ((status = 'VERIFIED') = (verified_amount is not null)),
    constraint ck_manual_payments_decided check ((status = 'SUBMITTED') = (decided_at is null and decided_by is null)),
    -- Nobody verifies a payment they recorded, or their own payment.
    constraint ck_manual_payments_two_people check (decided_by is null or (decided_by <> recorded_by and decided_by <> customer_id)),
    constraint ck_manual_payments_rejected_reason check (status <> 'REJECTED' or decision_note is not null)
);

-- The same bank / QR / receipt reference is counted once, whoever reports it.
create unique index ux_manual_payments_reference on manual_payments (method, reference_key) where status <> 'REJECTED';
create index ix_manual_payments_queue on manual_payments (created_at) where status = 'SUBMITTED';
create index ix_manual_payments_order on manual_payments (order_id, created_at);
create index ix_manual_payments_list on manual_payments (created_at, id);

-- Refunds now return either kind of payment.
alter table refunds alter column attempt_id drop not null;
alter table refunds add column manual_payment_id uuid references manual_payments (id);
alter table refunds add constraint ck_refunds_one_payment check ((attempt_id is null) <> (manual_payment_id is null));
create unique index ux_refunds_manual_reference on refunds (manual_payment_id, provider_reference) where status <> 'REJECTED';
