--liquibase formatted sql

--changeset mvm:order-tenant-011 splitStatements:false
-- Daily limits count per day (YYYY-MM-DD), beside the monthly (YYYY-MM) and running ('all') counts.
alter table quota_usage drop constraint quota_usage_period_check;
alter table quota_usage alter column period type varchar(10);
alter table quota_usage add constraint quota_usage_period_check
    check (period = 'all' or period ~ '^[0-9]{4}-[0-9]{2}(-[0-9]{2})?$');
