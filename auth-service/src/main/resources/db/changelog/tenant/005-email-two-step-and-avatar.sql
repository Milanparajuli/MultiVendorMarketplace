--liquibase formatted sql

--changeset mvm:auth-tenant-005 splitStatements:false
-- Two-step sign-in may use an emailed code instead of an authenticator app (then there is no secret).
alter table user_two_factor add column method varchar(10) not null default 'APP' check (method in ('APP', 'EMAIL'));
alter table user_two_factor alter column secret_encrypted drop not null;
alter table user_two_factor add constraint ck_user_two_factor_secret check (method = 'EMAIL' or secret_encrypted is not null);
-- The profile photo: a path served by the marketplace's media endpoint.
alter table users add column avatar_url varchar(300);
