--liquibase formatted sql

--changeset mvm:payment-tenant-004 splitStatements:false
-- Several QR codes customers can pay to, each with a name ("Fonepay - NIC Asia", "eSewa"): when one does not
-- scan, the customer picks another. The image is uploaded (stored here, at most 1 MB) or, for codes set up
-- before uploads, an https link.
create table payment_qr_codes (
    id           uuid primary key,
    name         varchar(60)  not null,
    image        bytea,
    content_type varchar(20)  check (content_type in ('image/png', 'image/jpeg', 'image/webp')),
    image_url    varchar(500) check (image_url is null or image_url like 'https://%'),
    active       boolean      not null default true,
    position     integer      not null default 0,
    created_by   uuid         not null,
    created_at   timestamptz  not null,
    updated_at   timestamptz  not null,
    deleted_at   timestamptz,
    check ((image is null) <> (image_url is null)),
    check ((image is null) = (content_type is null)),
    check (image is null or octet_length(image) <= 1048576)
);

create unique index ux_payment_qr_codes_name on payment_qr_codes (lower(name)) where deleted_at is null;

-- The one QR set up so far becomes the first named code.
insert into payment_qr_codes (id, name, image_url, active, position, created_by, created_at, updated_at)
select gen_random_uuid(), left(account_name, 60), qr_image_url, true, 0, updated_by, created_at, updated_at
from payment_instructions where method = 'QR' and qr_image_url is not null;

alter table payment_instructions drop constraint ck_payment_instructions_qr;

-- Which QR the customer paid to, so finance checks the right account.
alter table manual_payments add column qr_code_id uuid, add column qr_code_name varchar(60);

-- Daily collections: money received per day and method.
create index ix_manual_payments_verified_paid on manual_payments (paid_at) where status = 'VERIFIED';
create index ix_payment_attempts_paid_at on payment_attempts (paid_at) where status = 'PAID';
