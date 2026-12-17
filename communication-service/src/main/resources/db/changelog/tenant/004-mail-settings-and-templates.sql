--liquibase formatted sql

--changeset mvm:communication-tenant-004 splitStatements:false
-- The marketplace's own SMTP account and email wording, edited by its administrators. The SMTP password must be
-- usable in plain form to sign in to the mail server, so it is encrypted (ML-KEM-1024 + AES-256-GCM), not hashed.
create table mail_settings (
    id              smallint     primary key check (id = 1),
    enabled         boolean      not null,
    host            varchar(253) not null,
    port            integer      not null check (port between 1 and 65535),
    security        varchar(10)  not null check (security in ('STARTTLS', 'SSL')),
    username        varchar(254) not null,
    password_sealed text         not null,
    from_address    varchar(254) not null,
    from_name       varchar(80),
    updated_at      timestamptz  not null
);

create table email_templates (
    template_key varchar(60)   primary key,
    subject      varchar(200)  not null,
    body         varchar(4000) not null,
    footer       varchar(500)  not null,
    updated_at   timestamptz   not null
);

-- Variables the administrators define themselves (e.g. supportPhone), usable in every template.
create table template_variables (
    name  varchar(40)  primary key check (name ~ '^[a-z][A-Za-z0-9]{0,39}$'),
    value varchar(500) not null
);

alter table one_time_codes drop constraint one_time_codes_purpose_check;
alter table one_time_codes add constraint one_time_codes_purpose_check
    check (purpose in ('EMAIL_VERIFICATION', 'PASSWORD_RESET', 'SIGN_IN'));
