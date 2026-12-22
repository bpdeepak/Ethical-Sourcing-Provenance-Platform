#!/usr/bin/env bash
# Creates the esp namespace and its secrets from ${ENV_FILE:-.env}. Idempotent; shared by kind-deploy.sh and Tilt.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$ROOT/.tools/bin:$PATH"
cd "$ROOT"

CTX=kind-esp
NS=esp
ENV_FILE="${ENV_FILE:-.env}"
DB_NAMES=(supplier provenance compliance document_ai notification risk_ml)
SECRET_KEYS=(POSTGRES_PASSWORD KEYCLOAK_ADMIN_PASSWORD MINIO_ROOT_USER MINIO_ROOT_PASSWORD PROVENANCE_CLIENT_SECRET COMPLIANCE_CLIENT_SECRET NOTIFICATION_CLIENT_SECRET)

[[ -f "$ENV_FILE" ]] || { echo "env file '$ENV_FILE' not found (copy .env.example to .env)" >&2; exit 1; }

kubectl() { command kubectl --context "$CTX" "$@"; }

# env_value KEY: last non-empty value of KEY in the env file; fails when missing.
env_value() {
  local v
  v="$(grep -E "^$1=" "$ENV_FILE" | tail -n1 | cut -d= -f2-)" || true
  [[ -n "$v" ]] || { echo "$1 is missing or empty in $ENV_FILE" >&2; return 1; }
  printf '%s' "$v"
}

db_key() { echo "$(tr '[:lower:]' '[:upper:]' <<<"$1")_DB_PASSWORD"; }
role_secret() { echo "postgres-role-${1//_/-}"; }

# Secrets are written through a private temp file, never argv.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
chmod 700 "$tmp"

keys=("${SECRET_KEYS[@]}")
for db in "${DB_NAMES[@]}"; do keys+=("$(db_key "$db")"); done

for key in "${keys[@]}"; do
  # Own-line assignment so a missing key aborts under set -e (inside "$(...)" in an argument it would not).
  value="$(env_value "$key")"
  echo "$key=$value"
done >"$tmp/esp-secrets.env"

kubectl create namespace "$NS" --dry-run=client -o yaml | kubectl apply -f -
kubectl -n "$NS" create secret generic esp-secrets --from-env-file="$tmp/esp-secrets.env" \
  --dry-run=client -o yaml | kubectl apply -f -

# CNPG reads role passwords from kubernetes.io/basic-auth secrets.
basic_auth() { # <secret-name> <username> <password-key>
  local password
  password="$(env_value "$3")"
  printf '%s' "$2" >"$tmp/username"
  printf '%s' "$password" >"$tmp/password"
  kubectl -n "$NS" create secret generic "$1" --type=kubernetes.io/basic-auth \
    --from-file=username="$tmp/username" --from-file=password="$tmp/password" \
    --dry-run=client -o yaml | kubectl apply -f -
  kubectl -n "$NS" label secret "$1" cnpg.io/reload=true --overwrite >/dev/null
  rm -f "$tmp/username" "$tmp/password"
}
basic_auth postgres-superuser postgres POSTGRES_PASSWORD
for db in "${DB_NAMES[@]}"; do basic_auth "$(role_secret "$db")" "$db" "$(db_key "$db")"; done
