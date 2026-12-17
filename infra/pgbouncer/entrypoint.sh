#!/bin/sh
# Writes the one password PgBouncer keeps itself: the lookup login's. Marketplace logins' passwords are looked up in
# PostgreSQL on every sign-in (auth_query), so new marketplaces and password changes need nothing here.
set -eu
: "${PGBOUNCER_AUTH_PASSWORD:?PGBOUNCER_AUTH_PASSWORD is required}"
umask 077
printf '"pgbouncer_auth" "%s"\n' "$(printf '%s' "$PGBOUNCER_AUTH_PASSWORD" | sed 's/"/""/g')" > /etc/pgbouncer/userlist.txt
exec pgbouncer /etc/pgbouncer/pgbouncer.ini
