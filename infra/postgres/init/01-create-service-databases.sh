#!/usr/bin/env bash
# Runs automatically when the Postgres volume is first created. Each service gets its own database and its own
# user, which owns only that database: a compromised service cannot read another service's data. A service's own
# database holds only platform tables; each marketplace's data is in the marketplace's own database.
# Safe to run again (existing roles and databases are left alone), to add the databases of new services:
#   docker compose -f infra/docker-compose.yml --env-file .env up -d postgres
#   docker compose -f infra/docker-compose.yml --env-file .env exec -T postgres bash /docker-entrypoint-initdb.d/01-create-service-databases.sh
set -euo pipefail

create_service_db() {
  local db="$1" user="$2" password="$3"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
       -v db="$db" -v usr="$user" -v pwd="$password" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'usr', :'pwd')
 WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'usr') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'db', :'usr')
 WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'db') \gexec
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
\connect :"db"
-- pg_trgm (substring search indexes) is a trusted extension: the owner may create it, but install it here anyway.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT ALL ON SCHEMA public TO :"usr";
SQL
}

create_service_db mvm_auth      mvm_auth      "${AUTH_DB_PASSWORD:?AUTH_DB_PASSWORD is required}"
create_service_db mvm_vendor    mvm_vendor    "${VENDOR_DB_PASSWORD:?VENDOR_DB_PASSWORD is required}"
create_service_db mvm_catalog   mvm_catalog   "${CATALOG_DB_PASSWORD:?CATALOG_DB_PASSWORD is required}"
create_service_db mvm_inventory mvm_inventory "${INVENTORY_DB_PASSWORD:?INVENTORY_DB_PASSWORD is required}"
create_service_db mvm_device    mvm_device    "${DEVICE_DB_PASSWORD:?DEVICE_DB_PASSWORD is required}"
create_service_db mvm_order     mvm_order     "${ORDER_DB_PASSWORD:?ORDER_DB_PASSWORD is required}"
create_service_db mvm_payment   mvm_payment   "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD is required}"
create_service_db mvm_communication mvm_communication "${COMMUNICATION_DB_PASSWORD:?COMMUNICATION_DB_PASSWORD is required}"
create_service_db mvm_scheduler mvm_scheduler "${SCHEDULER_DB_PASSWORD:?SCHEDULER_DB_PASSWORD is required}"
create_service_db mvm_tenant    mvm_tenant    "${TENANT_DB_PASSWORD:?TENANT_DB_PASSWORD is required}"
create_service_db mvm_transfer  mvm_transfer  "${TRANSFER_DB_PASSWORD:?TRANSFER_DB_PASSWORD is required}"
create_service_db mvm_finance   mvm_finance   "${FINANCE_DB_PASSWORD:?FINANCE_DB_PASSWORD is required}"
create_service_db mvm_accounting mvm_accounting "${ACCOUNTING_DB_PASSWORD:?ACCOUNTING_DB_PASSWORD is required}"

# Each marketplace gets its own database (mvm_t_<id>), created by tenant-service at onboarding: its login may create
# databases, and nothing more. The services' logins may only open the marketplace databases they are granted.
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres -c 'ALTER ROLE mvm_tenant CREATEDB'

