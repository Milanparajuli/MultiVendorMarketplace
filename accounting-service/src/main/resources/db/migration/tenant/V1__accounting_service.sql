-- accounting-service: one marketplace's data. Runs inside that marketplace's schema; add the domain tables above the
-- platform tables. Name extension objects with "public." (e.g. public.gin_trgm_ops): extensions live in public.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.

-- ---- platform tables (do not change) ------------------------------------------------------------------

-- Append-only audit trail (shared-persistence AuditTrail), written in the same transaction as the change.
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

-- Plan limits counted at the write they limit (shared-persistence QuotaCounter).
create table quota_usage (
    quota  varchar(40) not null,
    period varchar(7)  not null check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}$'),
    used   bigint      not null check (used >= 0),
    primary key (quota, period)
);
