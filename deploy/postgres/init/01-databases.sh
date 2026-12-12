#!/usr/bin/env bash
# Creates one database per service, owned by a same-named role. Safe to re-run.
set -euo pipefail

create_database() {
  local name="$1" password="$2"
  if [[ -z "$password" ]]; then
    echo "missing password for database '$name'" >&2
    exit 1
  fi
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
    -v name="$name" -v password="$password" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'name', :'password')
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = :'name')\gexec
SELECT format('ALTER ROLE %I PASSWORD %L', :'name', :'password')\gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'name', :'name')
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = :'name')\gexec
SELECT format('REVOKE CONNECT ON DATABASE %I FROM PUBLIC', :'name')\gexec
SQL
}

create_database supplier     "${SUPPLIER_DB_PASSWORD:-}"
create_database provenance   "${PROVENANCE_DB_PASSWORD:-}"
create_database compliance   "${COMPLIANCE_DB_PASSWORD:-}"
create_database document_ai  "${DOCUMENT_AI_DB_PASSWORD:-}"
create_database notification "${NOTIFICATION_DB_PASSWORD:-}"
create_database risk_ml      "${RISK_ML_DB_PASSWORD:-}"
