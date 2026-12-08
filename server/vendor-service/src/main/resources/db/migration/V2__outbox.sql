-- Transactional outbox: events are written in the same transaction as the change that caused them and
-- delivered afterwards, at least once, to each subscriber (see platform-commons OutboxRelay).
create table outbox_events (
    id           uuid primary key,
    event_type   varchar(100) not null,
    aggregate_id varchar(100) not null,
    payload      jsonb        not null,
    occurred_at  timestamptz  not null
);

create table outbox_deliveries (
    event_id        uuid         not null references outbox_events (id) on delete cascade,
    subscriber      varchar(60)  not null,
    attempts        integer      not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz  not null,
    lease_until     timestamptz,
    delivered_at    timestamptz,
    last_error      varchar(500),
    primary key (event_id, subscriber)
);

create index ix_outbox_deliveries_due on outbox_deliveries (next_attempt_at) where delivered_at is null;
create index ix_outbox_events_occurred on outbox_events (occurred_at);
