#!/usr/bin/env bash
# Creates the kind cluster `esp` and installs the operators it needs. Idempotent.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export PATH="$ROOT/.tools/bin:$PATH"
# shellcheck source=tools.versions
source "$ROOT/scripts/tools.versions"

CLUSTER=esp
CTX="kind-$CLUSTER"

for tool in docker kind kubectl helm; do
  command -v "$tool" >/dev/null || { echo "missing $tool (run 'make tools')" >&2; exit 1; }
done

if kind get clusters 2>/dev/null | grep -qx "$CLUSTER"; then
  echo "kind cluster '$CLUSTER' already exists"
else
  kind create cluster --config "$ROOT/deploy/kind/cluster.yaml"
fi

# Always pass the context: never touch whatever cluster kubectl currently points at.
kubectl() { command kubectl --context "$CTX" "$@"; }
helm() { command helm --kube-context "$CTX" "$@"; }

# Gateway API CRDs come bundled in this chart (crds.enabled=true by default).
helm upgrade --install eg oci://docker.io/envoyproxy/gateway-helm --version "$ENVOY_GATEWAY_VERSION" \
  --namespace envoy-gateway-system --create-namespace \
  --values "$ROOT/deploy/kind/operators-envoy-gateway.yaml" --wait --timeout 5m

helm upgrade --install strimzi oci://quay.io/strimzi-helm/strimzi-kafka-operator --version "$STRIMZI_VERSION" \
  --namespace strimzi-system --create-namespace \
  --values "$ROOT/deploy/kind/operators-strimzi.yaml" --wait --timeout 5m

helm upgrade --install cnpg cloudnative-pg --repo https://cloudnative-pg.github.io/charts \
  --version "$CNPG_CHART_VERSION" --namespace cnpg-system --create-namespace \
  --values "$ROOT/deploy/kind/operators-cnpg.yaml" --wait --timeout 5m

for ns in envoy-gateway-system strimzi-system cnpg-system; do
  kubectl -n "$ns" wait --for=condition=Available deployment --all --timeout=300s
done
echo "kind cluster '$CLUSTER' ready (context $CTX)"
