--liquibase formatted sql

--changeset mvm:tenant-platform-005 splitStatements:false
-- Where each marketplace's database is and its one login (docs/architecture/target-architecture.md section 6).
-- Passwords are sealed with ML-KEM-1024 + AES-256-GCM to tenant-service's key pair, which is kept outside the database.
create table tenant_database_routes (
    tenant_id             uuid primary key references tenants (id),
    -- jdbc:postgresql://host:port/ ; the database name is appended for connections
    server_url            varchar(400) not null check (server_url ~ '^jdbc:postgresql://[^/?]+/$'),
    database_name         varchar(63)  not null check (database_name ~ '^mvm_t_[a-z][a-z0-9_]{1,39}$'),
    username              varchar(63)  not null check (username ~ '^[a-z][a-z0-9_]{0,62}$'),
    password_sealed       text         not null,
    password_version      integer      not null default 1 check (password_version > 0),
    password_changed_at   timestamptz  not null,
    -- false: another server, reached with the admin login below (used only to create, change and drop)
    platform_server       boolean      not null,
    admin_username        varchar(63),
    admin_password_sealed text,
    created_at            timestamptz  not null,
    -- set once the database and its login exist; services get the route only after that
    ready_at              timestamptz,
    unique (server_url, database_name),
    unique (server_url, username),
    check (platform_server or (admin_username is not null and admin_password_sealed is not null))
);
