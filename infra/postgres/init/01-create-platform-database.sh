#!/usr/bin/env bash
# Runs automatically when the Postgres volume is first created. There are exactly two kinds of database:
#   mvm_platform  the control plane: one or two schemas per service, each owned by that service's login
#   mvm_t_<slug>  one per marketplace, created by tenant-service at onboarding (one schema per service inside), owned by
#                 that marketplace's own login, which can open nothing else
# A login can use only its own schemas: a compromised service cannot read another service's data. Logins get no
# CREATE on mvm_platform, so nobody adds schemas at run time. Safe to run again (existing roles and schemas are left
# alone), e.g. after adding a service:
#   docker compose -f infra/docker-compose.yml --env-file .env exec -T postgres bash /docker-entrypoint-initdb.d/01-create-platform-database.sh
set -euo pipefail

psql() { command psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" "$@"; }

psql --dbname postgres <<'SQL'
SELECT 'CREATE DATABASE mvm_platform' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'mvm_platform') \gexec
REVOKE ALL ON DATABASE mvm_platform FROM PUBLIC;
SQL
psql --dbname mvm_platform <<'SQL'
-- Substring search indexes; extensions live in public, which nobody else may create objects in.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
SQL

# service_login <login> <password> <schema>...: the login, CONNECT on mvm_platform, and the schemas it owns there.
service_login() {
  local usr="$1" pwd="$2"; shift 2
  psql --dbname postgres -v usr="$usr" -v pwd="$pwd" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'usr', :'pwd')
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'usr') \gexec
GRANT CONNECT ON DATABASE mvm_platform TO :"usr";
-- May use the reserved slots (reserved_connections): platform work keeps going when marketplaces fill the rest.
GRANT pg_use_reserved_connections TO :"usr";
SQL
  for schema in "$@"; do
    psql --dbname mvm_platform -v usr="$usr" -v sch="$schema" <<'SQL'
CREATE SCHEMA IF NOT EXISTS :"sch" AUTHORIZATION :"usr";
SQL
  done
}

service_login mvm_auth          "${AUTH_DB_PASSWORD:?AUTH_DB_PASSWORD is required}"                   auth_platform auth_console
service_login mvm_vendor        "${VENDOR_DB_PASSWORD:?VENDOR_DB_PASSWORD is required}"               vendor_platform
service_login mvm_catalog       "${CATALOG_DB_PASSWORD:?CATALOG_DB_PASSWORD is required}"             catalog_platform
service_login mvm_inventory     "${INVENTORY_DB_PASSWORD:?INVENTORY_DB_PASSWORD is required}"         inventory_platform
service_login mvm_device        "${DEVICE_DB_PASSWORD:?DEVICE_DB_PASSWORD is required}"               device_platform device_console
service_login mvm_order         "${ORDER_DB_PASSWORD:?ORDER_DB_PASSWORD is required}"                 order_platform
service_login mvm_payment       "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD is required}"             payment_platform
service_login mvm_communication "${COMMUNICATION_DB_PASSWORD:?COMMUNICATION_DB_PASSWORD is required}" communication_platform
service_login mvm_scheduler     "${SCHEDULER_DB_PASSWORD:?SCHEDULER_DB_PASSWORD is required}"         scheduler
service_login mvm_tenant        "${TENANT_DB_PASSWORD:?TENANT_DB_PASSWORD is required}"               tenant_control
service_login mvm_transfer      "${TRANSFER_DB_PASSWORD:?TRANSFER_DB_PASSWORD is required}"           transfer_platform
service_login mvm_finance       "${FINANCE_DB_PASSWORD:?FINANCE_DB_PASSWORD is required}"             finance_platform
service_login mvm_accounting    "${ACCOUNTING_DB_PASSWORD:?ACCOUNTING_DB_PASSWORD is required}"       accounting_platform

# The root database login: tenant-service creates each marketplace's database and login with it, and becomes a member
# of every marketplace login, so it reaches every marketplace database. Not a superuser. Services never use it.
psql --dbname postgres -v pwd="${MVM_ADMIN_DB_PASSWORD:?MVM_ADMIN_DB_PASSWORD is required}" <<'SQL'
SELECT format('CREATE ROLE mvm_admin LOGIN PASSWORD %L CREATEDB CREATEROLE', :'pwd')
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'mvm_admin') \gexec
-- Nobody but the root login (and postgres) may open the maintenance database.
REVOKE CONNECT ON DATABASE postgres FROM PUBLIC;
GRANT CONNECT ON DATABASE postgres TO mvm_admin;
GRANT pg_use_reserved_connections TO mvm_admin;
SQL

# PgBouncer's lookup login: it may call one function, which returns the password hash of a marketplace login only
# (never a superuser, the root login, the services' logins or roles that cannot log in).
psql --dbname postgres -v pwd="${PGBOUNCER_AUTH_PASSWORD:?PGBOUNCER_AUTH_PASSWORD is required}" <<'SQL'
SELECT format('CREATE ROLE pgbouncer_auth LOGIN PASSWORD %L', :'pwd')
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'pgbouncer_auth') \gexec
GRANT CONNECT ON DATABASE postgres TO pgbouncer_auth;
GRANT pg_use_reserved_connections TO pgbouncer_auth;
CREATE SCHEMA IF NOT EXISTS pgbouncer;
CREATE OR REPLACE FUNCTION pgbouncer.get_auth(p_usename text) RETURNS TABLE(usename name, passwd text)
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog AS $$
  SELECT rolname, rolpassword::text FROM pg_authid
   WHERE rolname = p_usename AND rolcanlogin AND NOT rolsuper AND NOT rolcreaterole AND NOT rolcreatedb
     AND rolname !~ '^(mvm|pg|pgbouncer)_'
$$;
REVOKE ALL ON FUNCTION pgbouncer.get_auth(text) FROM PUBLIC;
GRANT USAGE ON SCHEMA pgbouncer TO pgbouncer_auth;
GRANT EXECUTE ON FUNCTION pgbouncer.get_auth(text) TO pgbouncer_auth;
SQL
