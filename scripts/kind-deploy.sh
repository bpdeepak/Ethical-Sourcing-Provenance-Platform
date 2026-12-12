#!/usr/bin/env bash
# Builds the service images, loads them into kind and installs the esp chart. Idempotent.
# Secrets come from ${ENV_FILE:-.env}; SKIP_BUILD=1 reuses the images already built locally.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$ROOT/.tools/bin:$PATH"
cd "$ROOT"

CLUSTER=esp
CTX="kind-$CLUSTER"
NS=esp
ENV_FILE="${ENV_FILE:-.env}"
SERVICES=(supplier gateway)
DB_NAMES=(supplier provenance compliance document_ai notification risk_ml)
SECRET_KEYS=(POSTGRES_PASSWORD KEYCLOAK_ADMIN_PASSWORD MINIO_ROOT_USER MINIO_ROOT_PASSWORD)

for tool in docker kind kubectl helm; do
  command -v "$tool" >/dev/null || { echo "missing $tool (run 'make tools')" >&2; exit 1; }
done
[[ -f "$ENV_FILE" ]] || { echo "env file '$ENV_FILE' not found (copy .env.example to .env)" >&2; exit 1; }
kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || { echo "cluster '$CLUSTER' missing (run 'make kind-up')" >&2; exit 1; }

kubectl() { command kubectl --context "$CTX" "$@"; }
helm() { command helm --kube-context "$CTX" "$@"; }

# env_value KEY: last non-empty value of KEY in the env file; fails when missing.
env_value() {
  local v
  v="$(grep -E "^$1=" "$ENV_FILE" | tail -n1 | cut -d= -f2-)" || true
  [[ -n "$v" ]] || { echo "$1 is missing or empty in $ENV_FILE" >&2; return 1; }
  printf '%s' "$v"
}

db_key() { echo "$(tr '[:lower:]' '[:upper:]' <<<"$1")_DB_PASSWORD"; }
role_secret() { echo "postgres-role-${1//_/-}"; }

if [[ "${SKIP_BUILD:-0}" != 1 ]]; then
  for svc in "${SERVICES[@]}"; do
    docker build -f deploy/docker/java-service.Dockerfile --build-arg "SERVICE=$svc" -t "esp/$svc:latest" .
  done
fi
for svc in "${SERVICES[@]}"; do
  kind load docker-image "esp/$svc:latest" --name "$CLUSTER"
done

kubectl create namespace "$NS" --dry-run=client -o yaml | kubectl apply -f -

# Secrets are written through a private temp file, never argv.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
chmod 700 "$tmp"

{
  for key in "${SECRET_KEYS[@]}"; do echo "$key=$(env_value "$key")"; done
  for db in "${DB_NAMES[@]}"; do echo "$(db_key "$db")=$(env_value "$(db_key "$db")")"; done
} >"$tmp/esp-secrets.env"
kubectl -n "$NS" create secret generic esp-secrets --from-env-file="$tmp/esp-secrets.env" \
  --dry-run=client -o yaml | kubectl apply -f -

# CNPG reads role passwords from kubernetes.io/basic-auth secrets.
basic_auth() { # <secret-name> <username> <password-key>
  printf '%s' "$2" >"$tmp/username"
  printf '%s' "$(env_value "$3")" >"$tmp/password"
  kubectl -n "$NS" create secret generic "$1" --type=kubernetes.io/basic-auth \
    --from-file=username="$tmp/username" --from-file=password="$tmp/password" \
    --dry-run=client -o yaml | kubectl apply -f -
  kubectl -n "$NS" label secret "$1" cnpg.io/reload=true --overwrite >/dev/null
  rm -f "$tmp/username" "$tmp/password"
}
basic_auth postgres-superuser postgres POSTGRES_PASSWORD
for db in "${DB_NAMES[@]}"; do basic_auth "$(role_secret "$db")" "$db" "$(db_key "$db")"; done

helm dependency build deploy/helm/esp >/dev/null

# Pod annotations roll the pods when an image is rebuilt under the same tag or the shared env files change.
shared_sum="$(cat deploy/config/common.env deploy/config/env/kind.env | sha256sum | cut -c1-16)"
extra=(--set-string "gateway.podAnnotations.sharedConfig=$shared_sum" --set-string "supplier.podAnnotations.sharedConfig=$shared_sum")
for svc in "${SERVICES[@]}"; do
  id="$(docker image inspect --format '{{.Id}}' "esp/$svc:latest" | cut -d: -f2 | cut -c1-12)"
  extra+=(--set-string "$svc.podAnnotations.imageId=$id")
done

helm upgrade --install esp deploy/helm/esp --namespace "$NS" \
  --set-file config.common=deploy/config/common.env \
  --set-file config.env=deploy/config/env/kind.env \
  --set-file gateway.config.service=deploy/config/gateway.env \
  --set-file supplier.config.service=deploy/config/supplier.env \
  --set-file keycloak.realm=deploy/keycloak/realm-esp.json \
  "${extra[@]}"

# Helm does not wait on operator custom resources, so wait for them explicitly.
kubectl -n "$NS" wait --for=condition=Ready cluster.postgresql.cnpg.io/postgres --timeout=600s
kubectl -n "$NS" wait --for=condition=Ready kafka.kafka.strimzi.io/kafka --timeout=600s
for d in keycloak redis minio mailpit otel-lgtm supplier gateway; do
  kubectl -n "$NS" rollout status "deployment/$d" --timeout=600s
done
kubectl -n "$NS" wait --for=condition=Programmed gateway/esp --timeout=300s
echo "esp deployed to $CTX/$NS; try: make kind-smoke"
