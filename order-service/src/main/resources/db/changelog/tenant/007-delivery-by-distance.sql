--liquibase formatted sql

--changeset mvm:order-tenant-007 splitStatements:false
-- Delivery within the city priced by distance: the customer's pin, each store's pickup point, the marketplace's bands.
alter table addresses add column latitude  numeric(9, 6),
                      add column longitude numeric(9, 6),
                      add constraint ck_addresses_location check (
                          (latitude is null) = (longitude is null)
                          and (latitude is null or (latitude between -90 and 90 and longitude between -180 and 180)));

-- Where the order goes, as placed (the address may change later).
alter table customer_orders add column ship_latitude  numeric(9, 6),
                            add column ship_longitude numeric(9, 6);

-- Each store part's own delivery when priced by distance; null for orders with one flat charge.
alter table vendor_orders add column delivery_charge numeric(12, 2) check (delivery_charge >= 0),
                          add column distance_km     numeric(6, 1) check (distance_km >= 0);

-- One row: FLAT charges the marketplace's flat delivery charge once per order (as before); DISTANCE prices each
-- store part by the road distance (straight line x road_factor) through delivery_bands.
create table delivery_settings (
    id          smallint      primary key default 1 check (id = 1),
    mode        varchar(10)   not null default 'FLAT' check (mode in ('FLAT', 'DISTANCE')),
    road_factor numeric(3, 2) not null default 1.30 check (road_factor between 1.00 and 3.00),
    -- A store part whose goods (after discount) reach this amount is delivered free; null: never free.
    free_over   numeric(12, 2) check (free_over > 0),
    updated_by  varchar(80),
    updated_at  timestamptz   not null default now(),
    version     bigint        not null default 0
);
insert into delivery_settings (id) values (1);

-- Up to up_to_km of road distance costs charge; beyond the last band the marketplace does not deliver.
create table delivery_bands (
    up_to_km numeric(5, 1)  primary key check (up_to_km > 0 and up_to_km <= 200),
    charge   numeric(12, 2) not null check (charge >= 0)
);
