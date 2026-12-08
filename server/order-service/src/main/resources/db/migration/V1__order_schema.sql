-- order-service schema. Add the domain tables above the platform tables.
-- Conventions: uuid primary keys (UUIDv7, assigned by the application), timestamptz everywhere,
-- created_at/updated_at/version on every mutable table (BaseEntity), check constraints for every invariant,
-- indexes for every query in resources/mapper/*.xml, partial indexes for "active" subsets.


-- ---- address book (guide 6.2) ------------------------------------------------------------------------
-- Orders copy the address they used, so editing or deleting an address never changes a past order.
create table addresses (
    id             uuid primary key,
    customer_id    uuid         not null,
    label          varchar(40),
    recipient_name varchar(120) not null,
    phone          varchar(16)  not null,
    province       varchar(40)  not null,
    district       varchar(60)  not null,
    city           varchar(80)  not null,
    area           varchar(200) not null,
    landmark       varchar(200),
    is_default     boolean      not null default false,
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    version        bigint       not null default 0
);

create index ix_addresses_customer on addresses (customer_id, created_at);
-- At most one default address per customer.
create unique index ux_addresses_default on addresses (customer_id) where is_default;

-- ---- cart (guide 6.2) --------------------------------------------------------------------------------
create table cart_items (
    customer_id  uuid           not null,
    variant_id   uuid           not null,
    quantity     integer        not null check (quantity between 1 and 100),
    -- The price the customer saw when adding, so a later change can be pointed out (guide 6.3).
    price_at_add numeric(12, 2) not null check (price_at_add > 0),
    added_at     timestamptz    not null,
    updated_at   timestamptz    not null,
    primary key (customer_id, variant_id)
);

-- ---- coupons (guide 6.5; marketplace-funded) ---------------------------------------------------------
create table coupons (
    id                 uuid primary key,
    code               varchar(30)    not null unique check (code ~ '^[A-Z0-9][A-Z0-9_-]{2,29}$'),
    description        varchar(200),
    discount_type      varchar(10)    not null check (discount_type in ('FIXED', 'PERCENT')),
    -- FIXED: whole rupees off. PERCENT: basis points (1000 = 10%).
    discount_value     numeric(12, 2) not null check (discount_value > 0),
    max_discount       numeric(12, 2) check (max_discount > 0),
    min_order_value    numeric(12, 2) not null default 0 check (min_order_value >= 0),
    starts_at          timestamptz    not null,
    ends_at            timestamptz    not null,
    usage_limit        integer        check (usage_limit > 0),
    per_customer_limit integer        not null default 1 check (per_customer_limit > 0),
    used_count         integer        not null default 0 check (used_count >= 0),
    funded_by          varchar(20)    not null default 'MARKETPLACE' check (funded_by in ('MARKETPLACE')),
    active             boolean        not null default true,
    created_at         timestamptz    not null,
    updated_at         timestamptz    not null,
    version            bigint         not null default 0,
    check (ends_at > starts_at),
    check (discount_type <> 'PERCENT' or discount_value <= 10000),
    check (discount_type <> 'FIXED' or discount_value = trunc(discount_value)),
    check (usage_limit is null or used_count <= usage_limit)
);

-- ---- orders (guide 6.6, 7) ---------------------------------------------------------------------------
create sequence customer_order_number_seq start with 1001;

create table customer_orders (
    id                uuid primary key,
    order_number      varchar(20)    not null unique,
    customer_id       uuid           not null,
    -- The client's id for this checkout attempt: submitting twice returns the same order.
    checkout_id       uuid           not null,
    status            varchar(30)    not null check (status in ('PLACED', 'CONFIRMED', 'PARTIALLY_DISPATCHED', 'DISPATCHED',
                          'PARTIALLY_DELIVERED', 'DELIVERED', 'PARTIALLY_CANCELLED', 'CANCELLED')),
    payment_method    varchar(30)    not null check (payment_method in ('ESEWA', 'KHALTI', 'BANK_TRANSFER', 'QR', 'CASH_ON_DELIVERY')),
    payment_status    varchar(30)    not null check (payment_status in ('UNPAID', 'PARTIALLY_PAID', 'PAID', 'OVERPAID',
                          'PARTIALLY_REFUNDED', 'REFUNDED')),
    goods_subtotal    numeric(12, 2) not null check (goods_subtotal > 0),
    discount_total    numeric(12, 2) not null check (discount_total >= 0 and discount_total <= goods_subtotal),
    delivery_charge   numeric(12, 2) not null check (delivery_charge >= 0),
    -- What the customer owes now: active items' net value, plus delivery unless the whole order was cancelled.
    total_payable     numeric(12, 2) not null check (total_payable >= 0),
    verified_paid     numeric(12, 2) not null default 0 check (verified_paid >= 0),
    refunded          numeric(12, 2) not null default 0 check (refunded >= 0),
    -- Ordering of balance updates from payment-service; older updates are ignored.
    payment_sequence  bigint         not null default 0,
    coupon_id         uuid references coupons (id),
    coupon_code       varchar(30),
    -- Address snapshot.
    ship_recipient    varchar(120)   not null,
    ship_phone        varchar(16)    not null,
    ship_province     varchar(40)    not null,
    ship_district     varchar(60)    not null,
    ship_city         varchar(80)    not null,
    ship_area         varchar(200)   not null,
    ship_landmark     varchar(200),
    placed_at         timestamptz    not null,
    -- Prepaid orders not fully paid by then are cancelled (guide 6.8). Null for cash on delivery.
    payment_due_at    timestamptz,
    paid_at           timestamptz,
    cancelled_at      timestamptz,
    cancel_reason     varchar(500),
    created_at        timestamptz    not null,
    updated_at        timestamptz    not null,
    version           bigint         not null default 0,
    unique (customer_id, checkout_id),
    check ((payment_method = 'CASH_ON_DELIVERY') = (payment_due_at is null))
);

create index ix_customer_orders_customer on customer_orders (customer_id, placed_at desc, id desc);
create index ix_customer_orders_placed on customer_orders (placed_at desc, id desc);
create index ix_customer_orders_payment_due on customer_orders (payment_due_at)
    where payment_due_at is not null and status <> 'CANCELLED' and payment_status in ('UNPAID', 'PARTIALLY_PAID');

create table vendor_orders (
    id                    uuid primary key,
    customer_order_id     uuid           not null references customer_orders (id),
    order_number          varchar(24)    not null unique,
    vendor_id             uuid           not null,
    vendor_name           varchar(120),
    status                varchar(30)    not null check (status in ('AWAITING_ACCEPTANCE', 'ACCEPTED', 'DISPATCHED',
                              'DELIVERY_FAILED', 'DELIVERED', 'REJECTED', 'CANCELLED')),
    goods_subtotal        numeric(12, 2) not null check (goods_subtotal > 0),
    discount_total        numeric(12, 2) not null check (discount_total >= 0 and discount_total <= goods_subtotal),
    acceptance_due_at     timestamptz    not null,
    accepted_at           timestamptz,
    dispatched_at         timestamptz,
    delivered_at          timestamptz,
    delivery_attempts     integer        not null default 0 check (delivery_attempts >= 0),
    -- Who asked to cancel or reject (CUSTOMER, VENDOR, STAFF, SYSTEM) and why.
    cancelled_by          varchar(20)    check (cancelled_by in ('CUSTOMER', 'VENDOR', 'STAFF', 'SYSTEM')),
    cancel_reason         varchar(500),
    cancelled_at          timestamptz,
    created_at            timestamptz    not null,
    updated_at            timestamptz    not null,
    version               bigint         not null default 0,
    unique (customer_order_id, vendor_id),
    check ((status in ('REJECTED', 'CANCELLED')) = (cancelled_at is not null))
);

create index ix_vendor_orders_vendor on vendor_orders (vendor_id, created_at desc, id desc);
create index ix_vendor_orders_acceptance_due on vendor_orders (acceptance_due_at) where status = 'AWAITING_ACCEPTANCE';

create table order_items (
    id                    uuid primary key,
    vendor_order_id       uuid           not null references vendor_orders (id),
    variant_id            uuid           not null,
    product_id            uuid           not null,
    sku                   varchar(64)    not null,
    product_title         varchar(150)   not null,
    variant_name          varchar(80)    not null,
    image_url             varchar(500),
    unit_price            numeric(12, 2) not null check (unit_price > 0),
    quantity              integer        not null check (quantity between 1 and 100),
    line_total            numeric(12, 2) not null check (line_total = unit_price * quantity),
    -- This line's share of the coupon (guide 6.5); net_amount is what the customer pays for it.
    discount_share        numeric(12, 2) not null check (discount_share >= 0 and discount_share <= line_total),
    net_amount            numeric(12, 2) not null check (net_amount = line_total - discount_share),
    -- Frozen at checkout (guide 6.7): later changes to the category never alter this order.
    commission_rate_bps   integer        not null check (commission_rate_bps between 0 and 5000),
    return_window_days    integer        not null check (return_window_days between 0 and 90),
    return_window_ends_at timestamptz,
    created_at            timestamptz    not null,
    updated_at            timestamptz    not null,
    version               bigint         not null default 0,
    unique (vendor_order_id, variant_id)
);

create table coupon_redemptions (
    coupon_id         uuid           not null references coupons (id),
    customer_order_id uuid           not null references customer_orders (id),
    customer_id       uuid           not null,
    amount            numeric(12, 2) not null check (amount > 0),
    redeemed_at       timestamptz    not null,
    primary key (coupon_id, customer_order_id)
);

create index ix_coupon_redemptions_customer on coupon_redemptions (coupon_id, customer_id);

-- Every status change at both levels, with who and why (guide 7.5). Append-only.
create table order_status_history (
    id                uuid primary key,
    customer_order_id uuid         not null references customer_orders (id),
    vendor_order_id   uuid references vendor_orders (id),
    from_status       varchar(30),
    to_status         varchar(30)  not null,
    actor             varchar(100) not null,
    reason            varchar(500),
    occurred_at       timestamptz  not null
);

create index ix_order_status_history_order on order_status_history (customer_order_id, occurred_at);

-- Delivery attempts with proof or failure reason (guide 8.4, 8.5). Append-only.
create table delivery_events (
    id              uuid primary key,
    vendor_order_id uuid         not null references vendor_orders (id),
    attempt         integer      not null check (attempt > 0),
    outcome         varchar(20)  not null check (outcome in ('DELIVERED', 'FAILED')),
    proof_type      varchar(30)  check (proof_type in ('CUSTOMER_CONFIRMATION', 'RIDER_RECORD', 'COURIER_CONFIRMATION')),
    proof_reference varchar(200),
    failure_reason  varchar(30)  check (failure_reason in ('CUSTOMER_UNREACHABLE', 'CUSTOMER_REFUSED', 'WRONG_ADDRESS',
                        'DAMAGED_OR_WRONG_ITEM', 'LOST_BY_COURIER', 'OTHER')),
    cost_borne_by   varchar(20)  check (cost_borne_by in ('CUSTOMER', 'VENDOR', 'COURIER', 'MARKETPLACE')),
    notes           varchar(500),
    recorded_by     varchar(100) not null,
    occurred_at     timestamptz  not null,
    check ((outcome = 'DELIVERED') = (proof_type is not null and proof_reference is not null)),
    check ((outcome = 'FAILED') = (failure_reason is not null and cost_borne_by is not null))
);

create index ix_delivery_events_vendor_order on delivery_events (vendor_order_id, occurred_at);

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
create trigger trg_order_status_history_append_only
    before update or delete on order_status_history
    for each statement execute function forbid_append_only_change();
create trigger trg_delivery_events_append_only
    before update or delete on delivery_events
    for each statement execute function forbid_append_only_change();

-- Transactional outbox (common-data OutboxPublisher/OutboxRelay): events this service publishes.
create table outbox_events (
    id           uuid primary key,
    event_type   varchar(100) not null,
    aggregate_id varchar(100) not null,
    payload      jsonb        not null,
    occurred_at  timestamptz  not null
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
