--liquibase formatted sql

--changeset mvm:inventory-tenant-002 splitStatements:false
-- Each store's warehouses (or shops, pickup points). Stock totals per variant stay in stock_items, which checkout
-- and reservations use; warehouse_stock says where those units physically are. The two always add up.
create table warehouses (
    id         uuid primary key,
    vendor_id  uuid        not null,
    name       varchar(80) not null,
    code       varchar(20) not null,
    province   varchar(40),
    district   varchar(60),
    city       varchar(60),
    area       varchar(150),
    phone      varchar(20),
    -- Where restocks go when no warehouse is named, and where dispatches take units from first.
    is_default boolean     not null default false,
    active     boolean     not null default true,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version    bigint      not null default 0,
    unique (vendor_id, code),
    check (active or not is_default)
);

create unique index ux_warehouses_default on warehouses (vendor_id) where is_default;

create table warehouse_stock (
    warehouse_id uuid        not null references warehouses (id),
    variant_id   uuid        not null references stock_items (variant_id),
    physical     integer     not null default 0 check (physical >= 0),
    damaged      integer     not null default 0 check (damaged >= 0),
    updated_at   timestamptz not null,
    primary key (warehouse_id, variant_id)
);

create index ix_warehouse_stock_variant on warehouse_stock (variant_id);

-- The warehouse a movement happened in; a transfer also names where the units went.
alter table stock_movements add column warehouse_id    uuid references warehouses (id),
                            add column to_warehouse_id uuid references warehouses (id);

-- Stock recorded before warehouses existed is in each store's main warehouse.
insert into warehouses (id, vendor_id, name, code, is_default, active, created_at, updated_at)
select gen_random_uuid(), v.vendor_id, 'Main warehouse', 'MAIN', true, true, now(), now()
from (select distinct vendor_id from stock_items) v;

insert into warehouse_stock (warehouse_id, variant_id, physical, damaged, updated_at)
select w.id, s.variant_id, s.physical, s.damaged, now()
from stock_items s join warehouses w on w.vendor_id = s.vendor_id and w.is_default
where s.physical > 0 or s.damaged > 0;
