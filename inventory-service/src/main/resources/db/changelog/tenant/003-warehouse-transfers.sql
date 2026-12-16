--liquibase formatted sql

--changeset mvm:inventory-tenant-003 splitStatements:false
-- Transfers between a store's warehouses (transfer-service). A transfer takes units out of its source warehouse when it
-- is dispatched (TRANSFER_OUT) and puts what arrived into its destination (TRANSFER_IN), both with the transfer number
-- as reference. Each transfer, variant and direction is booked once, however often the call is retried.
create unique index ux_stock_movements_transfer on stock_movements (reference, variant_id, movement_type)
    where movement_type in ('TRANSFER_OUT', 'TRANSFER_IN');
