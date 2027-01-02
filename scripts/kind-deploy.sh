#!/usr/bin/env bash
# Builds the service images, loads them into kind and installs the esp chart. Idempotent.
# Secrets come from ${ENV_FILE:-.env}; SKIP_BUILD=1 reuses the images already built locally; KIND_FULL=1 adds Grafana and MinIO.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$ROOT/.tools/bin:$PATH"
cd "$ROOT"

CLUSTER=esp
CTX="kind-$CLUSTER"
NS=esp
ENV_FILE="${ENV_FILE:-.env}"
SERVICES=(supplier provenance compliance notification gateway)

for tool in docker kind kubectl helm; do
  command -v "$tool" >/dev/null || { echo "missing $tool (run 'make tools')" >&2; exit 1; }
done
[[ -f "$ENV_FILE" ]] || { echo "env file '$ENV_FILE' not found (copy .env.example to .env)" >&2; exit 1; }
kind get clusters 2>/dev/null | grep -qx "$CLUSTER" || { echo "cluster '$CLUSTER' missing (run 'make kind-up')" >&2; exit 1; }

kubectl() { command kubectl --context "$CTX" "$@"; }
helm() { command helm --kube-context "$CTX" "$@"; }

# Secrets first so a missing env key fails before the slow image build.
"$ROOT/scripts/kind-secrets.sh"

if [[ "${SKIP_BUILD:-0}" != 1 ]]; then
  for svc in "${SERVICES[@]}"; do
    docker build -f deploy/docker/java-service.Dockerfile --build-arg "SERVICE=$svc" -t "esp/$svc:latest" .
  done
fi
if [[ "${SKIP_BUILD:-0}" != 1 ]]; then
  docker build -f deploy/docker/frontend.Dockerfile -t esp/frontend:latest .
fi
for svc in "${SERVICES[@]}" frontend; do
  kind load docker-image "esp/$svc:latest" --name "$CLUSTER"
done

helm dependency build deploy/helm/esp >/dev/null

# Pod annotations roll the pods when an image is rebuilt under the same tag or the shared env files change.
shared_sum="$({ cat deploy/config/common.env deploy/config/env/kind.env; echo "full=${KIND_FULL:-0}"; } | sha256sum | cut -c1-16)"
extra=(--set-string "gateway.podAnnotations.sharedConfig=$shared_sum" --set-string "supplier.podAnnotations.sharedConfig=$shared_sum" --set-string "provenance.podAnnotations.sharedConfig=$shared_sum" --set-string "compliance.podAnnotations.sharedConfig=$shared_sum" --set-string "notification.podAnnotations.sharedConfig=$shared_sum" --set-string "frontend.podAnnotations.sharedConfig=$shared_sum")
for svc in "${SERVICES[@]}" frontend; do
  id="$(docker image inspect --format '{{.Id}}' "esp/$svc:latest" | cut -d: -f2 | cut -c1-12)"
  extra+=(--set-string "$svc.podAnnotations.imageId=$id")
done

chart_flags=()
while IFS= read -r flag; do chart_flags+=("$flag"); done < <("$ROOT/scripts/chart-flags.sh")

helm upgrade --install esp deploy/helm/esp --namespace "$NS" \
  "${chart_flags[@]}" \
  "${extra[@]}"

# Helm does not wait on operator custom resources, so wait for them explicitly.
kubectl -n "$NS" wait --for=condition=Ready cluster.postgresql.cnpg.io/postgres --timeout=600s
kubectl -n "$NS" wait --for=condition=Ready kafka.kafka.strimzi.io/kafka --timeout=600s
deployments=(keycloak redis mailpit supplier provenance compliance notification gateway frontend)
[[ "${KIND_FULL:-0}" == 1 ]] && deployments+=(minio otel-lgtm)
for d in "${deployments[@]}"; do
  kubectl -n "$NS" rollout status "deployment/$d" --timeout=600s
done
kubectl -n "$NS" wait --for=condition=Programmed gateway/esp --timeout=300s
echo "esp deployed to $CTX/$NS; try: make kind-smoke"
