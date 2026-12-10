#!/usr/bin/env bash
# Moves marketplaces created before "one database per marketplace" into their own databases.
#
# Before: each service's database (mvm_order, ...) held one schema per marketplace (t_<id>).
# After:  each marketplace has its own database (mvm_t_<id>) with one schema per service (order_service, ...),
#         owned by that service's login. The services' own databases keep only platform tables.
#
# Run with the services stopped (Postgres running), once their outboxes are empty, then start them:
#   docker compose -f infra/docker-compose.yml --env-file .env stop $(docker compose -f infra/docker-compose.yml --env-file .env config --services | grep -- -service)
#   scripts/move-tenants-to-own-databases.sh            # copies; the old schemas are kept
#   docker compose -f infra/docker-compose.yml --env-file .env up -d
#   scripts/move-tenants-to-own-databases.sh --drop-old # once everything works: removes the old t_<id> schemas
#
# Safe to run again: a marketplace whose service schema already exists in its database is skipped.
set -euo pipefail
cd "$(dirname "$0")/.."

DROP_OLD=false
[[ "${1:-}" == "--drop-old" ]] && DROP_OLD=true

# service database (and login) -> its schema inside every marketplace database
SERVICES="mvm_auth:auth_service mvm_vendor:vendor_service mvm_catalog:catalog_service mvm_inventory:inventory_service
mvm_device:device_service mvm_order:order_service mvm_payment:payment_service mvm_communication:communication_service
mvm_transfer:transfer_service mvm_finance:finance_service mvm_accounting:accounting_service"
LOGINS="mvm_auth mvm_vendor mvm_catalog mvm_inventory mvm_device mvm_order mvm_payment mvm_communication mvm_transfer mvm_finance mvm_accounting"

docker compose -f infra/docker-compose.yml --env-file .env exec -T \
  -e SERVICES="$SERVICES" -e LOGINS="$LOGINS" -e DROP_OLD="$DROP_OLD" postgres bash -s <<'IN_CONTAINER'
set -euo pipefail
su() { psql -v ON_ERROR_STOP=1 -qAt --username "$POSTGRES_USER" "$@"; }

psql -q --username "$POSTGRES_USER" -d postgres -c 'ALTER ROLE mvm_tenant CREATEDB'

for pair in $SERVICES; do
  svc_db="${pair%%:*}"; schema="${pair##*:}"
  [[ -n "$(su -d postgres -c "select 1 from pg_database where datname = '$svc_db'")" ]] || continue
  for old in $(su -d "$svc_db" -c "select nspname from pg_namespace where nspname ~ '^t_[0-9a-f]{32}$' order by 1"); do
    hex="${old#t_}"; db="mvm_t_$hex"
    if [[ "$DROP_OLD" == "true" ]]; then
      if [[ -n "$(su -d postgres -c "select 1 from pg_database where datname = '$db'")" ]] \
         && [[ -n "$(su -d "$db" -c "select 1 from pg_namespace where nspname = '$schema'")" ]]; then
        su -d "$svc_db" -c "drop schema \"$old\" cascade"
        echo "$svc_db: dropped $old (now in $db.$schema)"
      else
        echo "$svc_db: kept $old: not moved yet" >&2
      fi
      continue
    fi
    pending=0
    if [[ -n "$(su -d "$svc_db" -c "select to_regclass('public.outbox_deliveries')")" ]]; then
      pending=$(su -d "$svc_db" -c "select count(*) from public.outbox_deliveries d join public.outbox_events e on e.id = d.event_id
        where d.delivered_at is null and replace(e.tenant_id, '-', '') = '$hex'")
    fi
    [[ "$pending" == "0" ]] || echo "$svc_db: $pending undelivered events of $db stay in $svc_db (they are still relayed from there)" >&2
    if [[ -z "$(su -d postgres -c "select 1 from pg_database where datname = '$db'")" ]]; then
      su -d postgres -c "create database \"$db\" owner mvm_tenant"
      echo "created $db"
    fi
    su -d postgres -c "revoke all on database \"$db\" from public"
    for login in $LOGINS; do su -d postgres -c "grant connect, create, temporary on database \"$db\" to \"$login\""; done
    su -d "$db" -c "set client_min_messages = warning" -c "create extension if not exists pg_trgm" -c "revoke create on schema public from public"
    if [[ -n "$(su -d "$db" -c "select 1 from pg_namespace where nspname = '$schema'")" ]]; then
      echo "$db.$schema exists: skipped"
      continue
    fi
    # Restored as the service's login, so it owns its schema; then renamed from t_<id> to the service's name.
    pg_dump --username "$POSTGRES_USER" -d "$svc_db" -n "$old" --no-owner --no-privileges \
      | psql -v ON_ERROR_STOP=1 -q --username "$svc_db" -d "$db" >/dev/null
    psql -v ON_ERROR_STOP=1 -q --username "$svc_db" -d "$db" -c "alter schema \"$old\" rename to \"$schema\""
    echo "$svc_db.$old -> $db.$schema"
  done
done
IN_CONTAINER
