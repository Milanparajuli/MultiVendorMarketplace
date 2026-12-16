Services that receive events need this table (already created in every marketplace schema by
`db/changelog/shared/tenant.yaml`; copy into a service's platform changelog only for platform-level events):

```sql
create table inbox_events (
    id          uuid primary key,
    event_type  varchar(100) not null,
    source      varchar(60)  not null,
    received_at timestamptz  not null
);
create index ix_inbox_events_received on inbox_events (received_at);
```

Services that publish events need `outbox_events` and `outbox_deliveries` (see vendor-service `V2__outbox.sql`).
