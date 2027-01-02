#!/usr/bin/env bash
# Prints the helm --set-file flags the esp chart needs, one per line. Usage: chart-flags.sh [base-dir] (default: repo-relative paths)
set -euo pipefail

base="${1:+${1%/}/}"
for pair in \
  config.common=deploy/config/common.env \
  config.env=deploy/config/env/kind.env \
  gateway.config.service=deploy/config/gateway.env \
  supplier.config.service=deploy/config/supplier.env \
  provenance.config.service=deploy/config/provenance.env \
  compliance.config.service=deploy/config/compliance.env \
  notification.config.service=deploy/config/notification.env \
  frontend.config.service=deploy/config/frontend.env \
  keycloak.realm=deploy/keycloak/realm-esp.json; do
  echo "--set-file=${pair%%=*}=${base}${pair#*=}"
done

# KIND_FULL=1 adds Grafana (with OTel export) and MinIO.
if [[ "${KIND_FULL:-0}" == 1 ]]; then
  echo "--set=infra.otel-lgtm.enabled=true"
  echo "--set=infra.minio.enabled=true"
fi
