--liquibase formatted sql

--changeset mvm:communication-tenant-002 splitStatements:false
-- Notifications to marketplace staff by role (e.g. FINANCE: a payment waiting over a day), and campaigns.

alter table notification_requests add column role varchar(20) check (role in ('ADMIN', 'MODERATOR', 'FINANCE'));
alter table notification_requests drop constraint notification_requests_check;
alter table notification_requests add constraint ck_notification_requests_one_target
    check (num_nonnulls(user_id, vendor_id, role) = 1);
drop index ux_notification_requests_event;
create unique index ux_notification_requests_event
    on notification_requests (event_id, kind, coalesce(user_id::text, vendor_id::text, role));

-- A campaign: an offer or announcement the marketplace sends to customers, store teams or everyone. It reaches each
-- person's notification list the next time their app asks (the app polls), and customers' offers can also show on
-- the storefront. Ended early with ended_at; never deleted (evidence of what was promised).
create table campaigns (
    id                 uuid primary key,
    title              varchar(120) not null,
    body               varchar(500) not null,
    -- A path in the web app (e.g. /products?category=phones), never another site.
    link               varchar(300) check (link is null or link ~ '^/[^/]'),
    image_url          varchar(500) check (image_url is null or image_url ~ '^https://'),
    coupon_code        varchar(40),
    audience           varchar(10)  not null check (audience in ('CUSTOMERS', 'STORES', 'EVERYONE')),
    show_on_storefront boolean      not null default false,
    starts_at          timestamptz  not null,
    ends_at            timestamptz  not null,
    ended_at           timestamptz,
    created_by         varchar(100) not null,
    created_at         timestamptz  not null,
    updated_at         timestamptz  not null,
    version            bigint       not null default 0,
    check (ends_at > starts_at),
    check (not show_on_storefront or audience <> 'STORES')
);

create index ix_campaigns_live on campaigns (starts_at, ends_at) where ended_at is null;

alter table notifications alter column request_id drop not null;
alter table notifications add column campaign_id uuid references campaigns (id);
alter table notifications add constraint ck_notifications_source check ((request_id is null) <> (campaign_id is null));
create unique index ux_notifications_campaign on notifications (campaign_id, user_id) where campaign_id is not null;
