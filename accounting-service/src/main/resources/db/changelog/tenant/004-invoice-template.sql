--liquibase formatted sql

--changeset mvm:accounting-tenant-004 splitStatements:false
-- How the marketplace's invoices look. One row at most; the legally required fields are fixed and not stored here.
create table invoice_template (
    id              boolean primary key default true check (id),
    logo_url        varchar(500),
    contact_line    varchar(200),
    terms           varchar(1000),
    footer_note     varchar(300),
    signature_label varchar(80)
);
