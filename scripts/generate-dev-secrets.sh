#!/usr/bin/env bash
# Creates or completes .env with random secrets, and secrets/jwt-signing.pem, for local development.
# Existing values are never changed: run it again after pulling new services and it only adds what is missing.
# Never use these values outside your machine.
set -euo pipefail

cd "$(dirname "$0")/.."

command -v openssl >/dev/null || { echo "openssl is required" >&2; exit 1; }

random() { openssl rand -base64 48 | tr -d '/+=\n' | cut -c1-"$1"; }

mkdir -p secrets
chmod 700 secrets
if [[ ! -e secrets/jwt-signing.pem ]]; then
  openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out secrets/jwt-signing.pem 2>/dev/null
  # The directory (0700) keeps the key private on this machine; the file itself must be readable by the
  # container's non-root user, because Compose bind-mounts file secrets with host permissions.
  chmod 644 secrets/jwt-signing.pem
  echo "Created secrets/jwt-signing.pem"
fi

# pgAdmin's registered server (mounted by infra/docker-compose.yml). If Compose ever started without it, Docker
# created a folder with this name: replace it with the file.
pgadmin_servers=infra/pgadmin/servers.json
if [[ -d $pgadmin_servers ]]; then rm -rf "$pgadmin_servers"; fi
if [[ ! -f $pgadmin_servers ]]; then
  mkdir -p infra/pgadmin
  cat > "$pgadmin_servers" <<'JSON'
{
  "Servers": {
    "1": {
      "Name": "mvm (local)",
      "Group": "Servers",
      "Host": "postgres",
      "Port": 5432,
      "MaintenanceDB": "postgres",
      "Username": "postgres",
      "PassFile": "/var/lib/pgadmin/pgpass",
      "SSLMode": "prefer"
    }
  }
}
JSON
  echo "Created $pgadmin_servers"
fi

umask 077
touch .env
# identity-service was renamed auth-service: keep the existing database password under its new name.
if grep -q '^IDENTITY_DB_PASSWORD=' .env && ! grep -q '^AUTH_DB_PASSWORD=' .env; then
  sed -i.bak 's/^IDENTITY_DB_PASSWORD=/AUTH_DB_PASSWORD=/' .env && rm -f .env.bak
  echo "Renamed IDENTITY_DB_PASSWORD to AUTH_DB_PASSWORD"
fi

added=()
ensure() {
  local key="$1" value="$2"
  if ! grep -q "^${key}=" .env; then
    printf '%s=%s\n' "$key" "$value" >> .env
    added+=("$key")
  fi
}

ensure POSTGRES_PASSWORD "$(random 32)"
ensure AUTH_DB_PASSWORD "$(random 32)"
ensure VENDOR_DB_PASSWORD "$(random 32)"
ensure CATALOG_DB_PASSWORD "$(random 32)"
ensure INVENTORY_DB_PASSWORD "$(random 32)"
ensure DEVICE_DB_PASSWORD "$(random 32)"
ensure ORDER_DB_PASSWORD "$(random 32)"
ensure PAYMENT_DB_PASSWORD "$(random 32)"
ensure SCHEDULER_DB_PASSWORD "$(random 32)"
ensure TENANT_DB_PASSWORD "$(random 32)"
ensure COMMUNICATION_DB_PASSWORD "$(random 32)"
ensure TRANSFER_DB_PASSWORD "$(random 32)"
ensure FINANCE_DB_PASSWORD "$(random 32)"
ensure ACCOUNTING_DB_PASSWORD "$(random 32)"
ensure JWT_ISSUER mvm-auth
ensure JWT_PRIVATE_KEY_PATH "$(pwd)/secrets/jwt-signing.pem"
ensure AUTH_SERVICE_CLIENT_SECRET "$(random 48)"
ensure VENDOR_SERVICE_CLIENT_SECRET "$(random 48)"
ensure CATALOG_SERVICE_CLIENT_SECRET "$(random 48)"
ensure INVENTORY_SERVICE_CLIENT_SECRET "$(random 48)"
ensure DEVICE_SERVICE_CLIENT_SECRET "$(random 48)"
ensure ORDER_SERVICE_CLIENT_SECRET "$(random 48)"
ensure PAYMENT_SERVICE_CLIENT_SECRET "$(random 48)"
ensure SCHEDULER_SERVICE_CLIENT_SECRET "$(random 48)"
ensure TENANT_SERVICE_CLIENT_SECRET "$(random 48)"
ensure GATEWAY_SERVICE_CLIENT_SECRET "$(random 48)"
ensure COMMUNICATION_SERVICE_CLIENT_SECRET "$(random 48)"
ensure COMMUNICATION_CODE_SECRET "$(random 48)"
ensure TRANSFER_SERVICE_CLIENT_SECRET "$(random 48)"
ensure FINANCE_SERVICE_CLIENT_SECRET "$(random 48)"
ensure ACCOUNTING_SERVICE_CLIENT_SECRET "$(random 48)"
ensure AUTH_DATA_KEY "$(openssl rand -base64 32)"
ensure VENDOR_DATA_KEY "$(openssl rand -base64 32)"
ensure PAYMENT_MASTER_KEY "$(openssl rand -base64 32)"
ensure PAYMENT_RETURN_ORIGINS http://localhost:3000
# scripts/start.sh passes fixed values; otherwise a random password.
ensure BOOTSTRAP_ADMIN_EMAIL "${BOOTSTRAP_ADMIN_EMAIL:-admin@himalbazaar.local}"
ensure BOOTSTRAP_ADMIN_PASSWORD "${BOOTSTRAP_ADMIN_PASSWORD:-Admin-$(random 16)1}"
ensure SUPPORT_EMAIL acc@xyz.com
ensure GATEWAY_ALLOWED_ORIGINS http://localhost:3000
ensure API_PUBLIC_URL http://localhost:8088

if ((${#added[@]})); then
  echo "Added to .env: ${added[*]}"
else
  echo ".env already complete; nothing changed"
fi
echo "Bootstrap admin: $(grep '^BOOTSTRAP_ADMIN_EMAIL=' .env | cut -d= -f2) (password in .env)"
