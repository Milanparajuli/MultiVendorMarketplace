--liquibase formatted sql

--changeset mvm:order-tenant-003 splitStatements:false
-- Customer returns. A request names one delivered item and how many units; the store approves or rejects it, then
-- records the units as received. Received units reduce what the order owes (vendor_orders.returned_amount), so the
-- order shows the refund due and finance pays it through payment-service's two-person refund flow.
alter table vendor_orders add column returned_amount numeric(12, 2) not null default 0 check (returned_amount >= 0);

create table return_requests (
    id                uuid           primary key,
    customer_order_id uuid           not null references customer_orders (id),
    vendor_order_id   uuid           not null references vendor_orders (id),
    vendor_id         uuid           not null,
    customer_id       uuid           not null,
    variant_id        uuid           not null,
    quantity          integer        not null check (quantity between 1 and 1000),
    -- The item's paid amount (after its discount share) for these units.
    refund_amount     numeric(12, 2) not null check (refund_amount >= 0),
    reason            varchar(30)    not null check (reason in ('DAMAGED', 'WRONG_ITEM', 'NOT_AS_DESCRIBED', 'MISSING_PARTS',
                                                                'CHANGED_MIND', 'OTHER')),
    details           varchar(1000),
    status            varchar(20)    not null check (status in ('REQUESTED', 'CANCELLED', 'APPROVED', 'REJECTED', 'RECEIVED')),
    decision_note     varchar(500),
    resaleable        boolean,
    requested_at      timestamptz    not null,
    decided_at        timestamptz,
    decided_by        varchar(100),
    received_at       timestamptz,
    received_by       varchar(100),
    updated_at        timestamptz    not null,
    foreign key (vendor_order_id, variant_id) references order_items (vendor_order_id, variant_id),
    check (status <> 'REJECTED' or decision_note is not null),
    check ((status = 'RECEIVED') = (received_at is not null and resaleable is not null))
);

create index ix_return_requests_customer on return_requests (customer_id, requested_at desc, id desc);
create index ix_return_requests_vendor on return_requests (vendor_id, requested_at desc, id desc);
create index ix_return_requests_order on return_requests (customer_order_id);
create index ix_return_requests_status on return_requests (status, requested_at desc);
