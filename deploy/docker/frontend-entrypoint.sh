#!/bin/sh
# Renders runtime config under /tmp so the root filesystem can stay read-only.
set -eu

: "${ESP_AUTHORITY:?set ESP_AUTHORITY (OIDC issuer URL)}"
: "${ESP_CLIENT_ID:?set ESP_CLIENT_ID}"

out=/tmp/esp
mkdir -p "$out"

cat >"$out/config.js" <<JS
window.__ESP_CONFIG__ = {
  authority: "$ESP_AUTHORITY",
  clientId: "$ESP_CLIENT_ID",
  apiBase: "/api",
};
JS

# Without an upstream (kind routes /api at the edge) /api/ answers 404 instead of falling through to the SPA.
if [ -n "${GATEWAY_UPSTREAM:-}" ]; then
  cat >"$out/api-proxy.conf" <<CONF
location /api/ {
    proxy_pass $GATEWAY_UPSTREAM;
    proxy_set_header Host \$http_host;
    proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto \$scheme;
    proxy_read_timeout 60s;
}
CONF
else
  cat >"$out/api-proxy.conf" <<'CONF'
location /api/ {
    return 404;
}
CONF
fi
