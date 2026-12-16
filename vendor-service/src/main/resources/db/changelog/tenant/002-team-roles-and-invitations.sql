--liquibase formatted sql

--changeset mvm:vendor-tenant-002 splitStatements:false
-- Store roles (named sets of permissions), roles on members, and email invitations to join a store's team.

create table vendor_roles (
    id          uuid primary key,
    vendor_id   uuid         not null references vendors (id),
    name        varchar(60)  not null,
    description varchar(300),
    created_by  uuid         not null,
    created_at  timestamptz  not null,
    updated_at  timestamptz  not null,
    version     bigint       not null
);
create unique index ux_vendor_roles_name on vendor_roles (vendor_id, lower(name));

create table vendor_role_permissions (
    role_id    uuid        not null references vendor_roles (id) on delete cascade,
    permission varchar(40) not null,
    primary key (role_id, permission)
);

-- A role in use cannot be deleted (restrict): the service refuses first with a clear message.
create table vendor_member_roles (
    member_id uuid not null references vendor_members (id) on delete cascade,
    role_id   uuid not null references vendor_roles (id),
    primary key (member_id, role_id)
);
create index ix_vendor_member_roles_role on vendor_member_roles (role_id);

create table vendor_invitations (
    id          uuid primary key,
    vendor_id   uuid         not null references vendors (id),
    email       varchar(254) not null,
    -- SHA-256 of the token in the emailed link; the token itself is never stored.
    token_hash  varchar(64)  not null unique,
    status      varchar(20)  not null,
    expires_at  timestamptz  not null,
    invited_by  uuid         not null,
    accepted_by uuid,
    accepted_at timestamptz,
    created_at  timestamptz  not null,
    updated_at  timestamptz  not null,
    version     bigint       not null,
    constraint ck_vendor_invitations_status check (status in ('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED')),
    constraint ck_vendor_invitations_accepted check ((status = 'ACCEPTED') = (accepted_by is not null and accepted_at is not null))
);
-- One open invitation per person and store.
create unique index ux_vendor_invitations_pending on vendor_invitations (vendor_id, lower(email)) where status = 'PENDING';

create table vendor_invitation_permissions (
    invitation_id uuid        not null references vendor_invitations (id) on delete cascade,
    permission    varchar(40) not null,
    primary key (invitation_id, permission)
);

create table vendor_invitation_roles (
    invitation_id uuid not null references vendor_invitations (id) on delete cascade,
    role_id       uuid not null references vendor_roles (id),
    primary key (invitation_id, role_id)
);
create index ix_vendor_invitation_roles_role on vendor_invitation_roles (role_id);

-- Finer permissions: what staff could do under the old, broader ones they keep.
insert into vendor_member_permissions (member_id, permission)
select p.member_id, n.permission
from vendor_member_permissions p
join (values ('MANAGE_INVENTORY', 'MANAGE_WAREHOUSES'), ('MANAGE_INVENTORY', 'MANAGE_TRANSFERS'),
             ('MANAGE_INVENTORY', 'RECEIVE_TRANSFERS'), ('MANAGE_PRODUCTS', 'REPLY_REVIEWS'),
             ('MANAGE_ORDERS', 'MANAGE_RETURNS')) as n (old, permission) on n.old = p.permission
on conflict do nothing;
