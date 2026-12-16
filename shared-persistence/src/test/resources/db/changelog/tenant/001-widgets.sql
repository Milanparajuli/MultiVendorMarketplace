--liquibase formatted sql

--changeset mvm:test-tenant-001 splitStatements:false
create table widgets (id uuid primary key, name text not null);
create function widget_name(w widgets) returns text language sql as $$ select w.name $$;
