--liquibase formatted sql

--changeset mvm:tenant-platform-001 splitStatements:false
-- tenant-service schema: the marketplaces on the platform and what each may do. Global (not per tenant).

-- ---- plans ---------------------------------------------------------------------------------------------

create table plans (
    id            uuid primary key,
    code          varchar(40)   not null unique check (code ~ '^[A-Z][A-Z0-9_]{1,39}$'),
    name          varchar(80)   not null,
    description   varchar(500),
    monthly_price numeric(12, 2) not null check (monthly_price >= 0),
    active        boolean       not null,
    created_at    timestamptz   not null,
    updated_at    timestamptz   not null,
    version       bigint        not null
);

-- Feature and quota names are checked by the application against the Feature and Quota enums.
create table plan_features (
    plan_id uuid        not null references plans (id) on delete cascade,
    feature varchar(40) not null check (feature ~ '^[A-Z][A-Z0-9_]+$'),
    primary key (plan_id, feature)
);

-- A quota without a row is unlimited.
create table plan_limits (
    plan_id     uuid        not null references plans (id) on delete cascade,
    quota       varchar(40) not null check (quota ~ '^[A-Z][A-Z0-9_]+$'),
    limit_value bigint      not null check (limit_value >= 0),
    primary key (plan_id, quota)
);

-- ---- tenants -------------------------------------------------------------------------------------------

create table tenants (
    id                   uuid primary key,
    slug                 varchar(40)  not null unique check (slug ~ '^[a-z][a-z0-9-]{1,38}[a-z0-9]$'),
    name                 varchar(120) not null,
    legal_name           varchar(200) not null,
    contact_email        varchar(254) not null,
    contact_phone        varchar(16)  not null,
    plan_id              uuid         not null references plans (id),
    status               varchar(20)  not null check (status in ('PROVISIONING', 'ACTIVE', 'OVERDUE', 'SUSPENDED', 'TERMINATED')),
    status_reason        varchar(500),
    entitlements_version bigint       not null check (entitlements_version > 0),
    activated_at         timestamptz,
    created_at           timestamptz  not null,
    updated_at           timestamptz  not null,
    version              bigint       not null
);

create index ix_tenants_status on tenants (status, created_at);
create index ix_tenants_plan on tenants (plan_id);

-- The super-admin's exceptions to the plan, optionally until a date.
create table tenant_feature_overrides (
    tenant_id  uuid         not null references tenants (id),
    feature    varchar(40)  not null check (feature ~ '^[A-Z][A-Z0-9_]+$'),
    enabled    boolean      not null,
    expires_at timestamptz,
    reason     varchar(300) not null,
    set_by     varchar(100) not null,
    set_at     timestamptz  not null,
    primary key (tenant_id, feature)
);

-- limit_value null: unlimited for this tenant.
create table tenant_limit_overrides (
    tenant_id   uuid         not null references tenants (id),
    quota       varchar(40)  not null check (quota ~ '^[A-Z][A-Z0-9_]+$'),
    limit_value bigint check (limit_value >= 0),
    expires_at  timestamptz,
    reason      varchar(300) not null,
    set_by      varchar(100) not null,
    set_at      timestamptz  not null,
    primary key (tenant_id, quota)
);

create index ix_feature_overrides_expiry on tenant_feature_overrides (expires_at) where expires_at is not null;
create index ix_limit_overrides_expiry on tenant_limit_overrides (expires_at) where expires_at is not null;

-- Custom domains (the slug's subdomain needs no row). A domain routes only once verified.
create table tenant_domains (
    host               varchar(253) primary key check (host ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$'),
    tenant_id          uuid         not null references tenants (id),
    verification_token varchar(64)  not null,
    verified_at        timestamptz,
    created_at         timestamptz  not null
);

create index ix_tenant_domains_tenant on tenant_domains (tenant_id);

-- Which services have prepared a new tenant's data. The tenant becomes ACTIVE when all required ones have.
create table tenant_service_readiness (
    tenant_id uuid        not null references tenants (id),
    service   varchar(60) not null,
    ready_at  timestamptz not null,
    primary key (tenant_id, service)
);

-- Every status change, append-only.
create table tenant_status_history (
    id          uuid primary key,
    tenant_id   uuid         not null references tenants (id),
    from_status varchar(20),
    to_status   varchar(20)  not null,
    reason      varchar(500),
    actor       varchar(100) not null,
    changed_at  timestamptz  not null
);

create index ix_tenant_status_history on tenant_status_history (tenant_id, changed_at);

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

create function forbid_append_only_change() returns trigger
    language plpgsql as
$$
begin
    raise exception '% is append-only', tg_table_name;
end;
$$;

-- Attach the same trigger to every history table the domain adds.
create trigger trg_audit_log_append_only
    before update or delete on audit_log
    for each statement execute function forbid_append_only_change();

-- Transactional outbox (common-data OutboxPublisher/OutboxRelay): events this service publishes.
create table outbox_events (
    id           uuid primary key,
    event_type   varchar(100) not null,
    aggregate_id varchar(100) not null,
    payload      jsonb        not null,
    occurred_at  timestamptz  not null,
    tenant_id    varchar(36)
);

create table outbox_deliveries (
    event_id        uuid        not null references outbox_events (id) on delete cascade,
    subscriber      varchar(60) not null,
    attempts        integer     not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz not null,
    lease_until     timestamptz,
    delivered_at    timestamptz,
    last_error      varchar(500),
    primary key (event_id, subscriber)
);

create index ix_outbox_deliveries_due on outbox_deliveries (next_attempt_at) where delivered_at is null;
create index ix_outbox_events_occurred on outbox_events (occurred_at);

-- Inbox (common-data InboundEventService): ids of events already processed, so redelivery is a no-op.
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);

create index ix_inbox_events_received on inbox_events (received_at);

create trigger trg_tenant_status_history_append_only
    before update or delete on tenant_status_history
    for each statement execute function forbid_append_only_change();
