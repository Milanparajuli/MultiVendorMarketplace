--liquibase formatted sql

--changeset mvm:inventory-tenant-004 splitStatements:false
-- Where a warehouse is on the map: delivery within the city is priced by the distance from the store's pickup point.
alter table warehouses add column latitude  numeric(9, 6),
                       add column longitude numeric(9, 6),
                       add constraint ck_warehouses_location check (
                           (latitude is null) = (longitude is null)
                           and (latitude is null or (latitude between -90 and 90 and longitude between -180 and 180)));
