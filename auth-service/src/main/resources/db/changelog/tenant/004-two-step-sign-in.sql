--liquibase formatted sql

--changeset mvm:auth-tenant-004 splitStatements:false
-- Two-step sign-in with an authenticator app (TOTP, RFC 6238), available to every account.
-- The shared secret is encrypted (FieldEncryptor, bound to the user id); recovery codes and challenge tokens are
-- kept only as SHA-256 hashes.
create table user_two_factor (
    user_id          uuid         primary key references users (id) on delete cascade,
    secret_encrypted varchar(200) not null,
    -- null while being set up: on only once the user has entered a code from the app.
    enabled_at       timestamptz,
    -- The last 30-second step a code was accepted for, so one code cannot be used twice.
    last_used_step   bigint       not null default 0,
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null
);

create table two_factor_recovery_codes (
    id         uuid        primary key,
    user_id    uuid        not null references users (id) on delete cascade,
    code_hash  varchar(64) not null,
    used_at    timestamptz,
    created_at timestamptz not null,
    unique (user_id, code_hash)
);

-- After the password is right, sign-in waits for the code: the client holds this short-lived challenge.
create table two_factor_challenges (
    id         uuid        primary key,
    user_id    uuid        not null references users (id) on delete cascade,
    token_hash varchar(64) not null unique,
    expires_at timestamptz not null,
    attempts   integer     not null default 0 check (attempts between 0 and 5),
    used_at    timestamptz,
    created_at timestamptz not null
);
create index ix_two_factor_challenges_user on two_factor_challenges (user_id, created_at desc);
