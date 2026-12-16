--liquibase formatted sql

--changeset mvm:payment-tenant-001 splitStatements:false
-- payment-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- History tables (payment_attempt_history, provider_callbacks, audit_log) are append-only.
create function forbid_append_only_change() returns trigger
    language plpgsql as
$$
begin
    raise exception '% is append-only', tg_table_name;
end;
$$;

-- ---- keys ------------------------------------------------------------------------------------------------

-- Envelope encryption: this marketplace's data key, wrapped (AES-256-GCM) by the master key, which never
-- touches the database. Rotating the master key rewraps these rows; rotating a data key re-encrypts secrets.
create table data_keys (
    id            uuid primary key,
    wrapped_key   text        not null,
    master_key_id varchar(40) not null,
    active        boolean     not null,
    created_at    timestamptz not null
);

create unique index ux_data_keys_active on data_keys (active) where active;

-- The marketplace's own merchant credentials. A change adds a version and retires the previous one; retired
-- versions stay so that payments started with them can still be verified.
create table provider_credentials (
    id                uuid primary key,
    provider          varchar(20)  not null check (provider in ('ESEWA', 'KHALTI')),
    environment       varchar(10)  not null check (environment in ('TEST', 'LIVE')),
    merchant_code     varchar(64),
    secret_ciphertext text         not null,
    secret_hint       varchar(8)   not null,
    data_key_id       uuid         not null references data_keys (id),
    credential_version integer     not null check (credential_version > 0),
    active            boolean      not null,
    created_by        uuid         not null,
    created_at        timestamptz  not null,
    retired_at        timestamptz,
    constraint ck_provider_credentials_merchant check (provider <> 'ESEWA' or merchant_code is not null),
    constraint ck_provider_credentials_retired check (active = (retired_at is null)),
    unique (provider, credential_version)
);

create unique index ux_provider_credentials_active on provider_credentials (provider) where active;

-- ---- payment attempts ---------------------------------------------------------------------------------

-- One customer attempt to pay an order through a provider. Its id is the reference sent to the provider
-- (eSewa transaction_uuid, Khalti purchase_order_id). Only the provider's status API moves it to PAID.
create table payment_attempts (
    id                  uuid primary key,
    order_id            uuid          not null,
    order_number        varchar(40)   not null,
    customer_id         uuid          not null,
    provider            varchar(20)   not null check (provider in ('ESEWA', 'KHALTI')),
    credential_id       uuid          not null references provider_credentials (id),
    amount              numeric(12,2) not null check (amount > 0),
    status              varchar(20)   not null check (status in ('INITIATED', 'PENDING', 'PAID', 'FAILED', 'EXPIRED', 'CANCELLED', 'SUPERSEDED')),
    provider_reference  varchar(100),
    provider_txn_id     varchar(100),
    payment_url         varchar(500),
    paid_amount         numeric(12,2) check (paid_amount > 0),
    provider_status     varchar(40),
    ambiguous           boolean       not null default false,
    needs_review        boolean       not null default false,
    review_reason       varchar(300),
    expires_at          timestamptz   not null,
    watch_until         timestamptz   not null,
    next_check_at       timestamptz,
    last_checked_at     timestamptz,
    checks              integer       not null default 0 check (checks >= 0),
    paid_at             timestamptz,
    created_at          timestamptz   not null,
    updated_at          timestamptz   not null,
    version             bigint        not null,
    constraint ck_payment_attempts_paid check ((status = 'PAID') = (paid_at is not null and paid_amount is not null and provider_txn_id is not null))
);

-- At most one open attempt per order: a second one would let the customer pay twice.
create unique index ux_payment_attempts_open on payment_attempts (order_id) where status in ('INITIATED', 'PENDING');
-- The same provider transaction is credited once, whatever attempt reports it.
create unique index ux_payment_attempts_txn on payment_attempts (provider, provider_txn_id) where status = 'PAID';
create unique index ux_payment_attempts_reference on payment_attempts (provider, provider_reference) where provider_reference is not null;
create index ix_payment_attempts_due on payment_attempts (next_check_at) where next_check_at is not null;
create index ix_payment_attempts_order on payment_attempts (order_id, created_at);
create index ix_payment_attempts_review on payment_attempts (created_at) where needs_review;

-- What happened to each attempt, and why. Append-only.
create table payment_attempt_history (
    id              uuid primary key,
    attempt_id      uuid         not null references payment_attempts (id),
    from_status     varchar(20),
    to_status       varchar(20)  not null,
    source          varchar(20)  not null check (source in ('START', 'CALLBACK', 'VERIFY', 'RECONCILE', 'STAFF', 'SUPERSEDE')),
    provider_status varchar(40),
    note            varchar(300),
    occurred_at     timestamptz  not null
);

create index ix_payment_attempt_history_attempt on payment_attempt_history (attempt_id, occurred_at);

create trigger trg_payment_attempt_history_append_only
    before update or delete on payment_attempt_history
    for each statement execute function forbid_append_only_change();

-- Callbacks as received (signature result included), for investigation. Append-only.
create table provider_callbacks (
    id              uuid primary key,
    provider        varchar(20)  not null,
    attempt_id      uuid,
    signature_valid boolean,
    reported_status varchar(40),
    body            jsonb        not null,
    received_by     uuid         not null,
    received_at     timestamptz  not null
);

create trigger trg_provider_callbacks_append_only
    before update or delete on provider_callbacks
    for each statement execute function forbid_append_only_change();

-- ---- balances and refunds -----------------------------------------------------------------------------

-- What each order has received and refunded. Every change bumps the sequence; order-service applies the
-- totals only if the sequence is newer, so late or repeated events change nothing.
create table order_balances (
    order_id      uuid primary key,
    verified_paid numeric(12,2) not null check (verified_paid >= 0),
    refunded      numeric(12,2) not null check (refunded >= 0),
    sequence      bigint        not null check (sequence > 0),
    updated_at    timestamptz   not null,
    constraint ck_order_balances_refund_cap check (refunded <= verified_paid)
);

-- Refunds are recorded by one person and approved by another; the money is returned through the provider's
-- merchant portal and its reference recorded.
create table refunds (
    id                 uuid primary key,
    order_id           uuid          not null,
    attempt_id         uuid          not null references payment_attempts (id),
    amount             numeric(12,2) not null check (amount > 0),
    reason             varchar(300)  not null,
    provider_reference varchar(100)  not null,
    status             varchar(20)   not null check (status in ('REQUESTED', 'APPROVED', 'REJECTED')),
    requested_by       uuid          not null,
    decided_by         uuid,
    decision_note      varchar(300),
    decided_at         timestamptz,
    created_at         timestamptz   not null,
    updated_at         timestamptz   not null,
    version            bigint        not null,
    constraint ck_refunds_two_people check (decided_by is null or decided_by <> requested_by),
    constraint ck_refunds_decided check ((status = 'REQUESTED') = (decided_at is null))
);

create unique index ux_refunds_reference on refunds (attempt_id, provider_reference) where status <> 'REJECTED';
create index ix_refunds_order on refunds (order_id, created_at);

-- ---- idempotency ------------------------------------------------------------------------------------------

-- Idempotency-Key per caller: a retry with the same key and body gets the first response again.
create table idempotency_keys (
    actor           uuid         not null,
    idempotency_key varchar(100) not null,
    operation       varchar(60)  not null,
    request_hash    char(64)     not null,
    status          varchar(12)  not null check (status in ('IN_PROGRESS', 'DONE')),
    response_status integer,
    response_body   jsonb,
    created_at      timestamptz  not null,
    expires_at      timestamptz  not null,
    primary key (actor, idempotency_key)
);

create index ix_idempotency_keys_expiry on idempotency_keys (expires_at);

-- ---- platform tables (do not change) ------------------------------------------------------------------

-- Append-only audit trail (common-data AuditTrail), written in the same transaction as the change.
create table audit_log (
    id          uuid primary key,
    occurred_at timestamptz  not null,
    actor       varchar(100) not null,
    action      varchar(100) not null,
    entity_type varchar(100) not null,
    entity_id   varchar(100) not null,
    trace_id    varchar(64),
    details     jsonb        not null default '{}'::jsonb
);

create index ix_audit_log_entity on audit_log (entity_type, entity_id, occurred_at);

-- Attach the same trigger to every history table the domain adds.
create trigger trg_audit_log_append_only
    before update or delete on audit_log
    for each statement execute function forbid_append_only_change();

-- Plan limits counted at the write they limit (common-data QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
