--liquibase formatted sql

--changeset mvm:payment-tenant-005 splitStatements:false
-- QR pictures are files under the uploads folder; the database keeps only their path below it
-- (qr-codes/<tenant>/<code>-<time>.png). Codes uploaded into the database before (development only) are retired.
alter table payment_qr_codes add column image_path varchar(300)
    check (image_path ~ '^[A-Za-z0-9/_.-]+$' and image_path not like '%..%');
update payment_qr_codes set deleted_at = coalesce(deleted_at, now()), active = false where image is not null;
alter table payment_qr_codes drop column image, drop column content_type;
alter table payment_qr_codes add constraint ck_payment_qr_codes_picture
    check (deleted_at is not null or ((image_path is null) <> (image_url is null)));
