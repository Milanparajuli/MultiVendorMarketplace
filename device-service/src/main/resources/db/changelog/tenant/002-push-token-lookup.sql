--liquibase formatted sql

--changeset mvm:device-tenant-002 splitStatements:false
-- communication-service forgets a token Firebase reports as no longer registered: find it by value.
create index ix_devices_push_token on devices (push_token) where push_token is not null;
