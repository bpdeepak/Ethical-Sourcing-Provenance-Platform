#!/usr/bin/env bash
# Prints an access token for a demo user via the esp-dev client (dev/smoke only).
# Usage: scripts/get-token.sh <username> [keycloak-base-url]   (password: demo1234, override with ESP_PASSWORD)
set -euo pipefail

user="${1:?usage: get-token.sh <username> [keycloak-base-url]}"
base="${2:-http://localhost:${KEYCLOAK_HOST_PORT:-8180}}"

response="$(curl -sS "${base}/realms/esp/protocol/openid-connect/token" \
  -d grant_type=password \
  -d client_id=esp-dev \
  --data-urlencode "username=${user}" \
  --data-urlencode "password=${ESP_PASSWORD:-demo1234}")"

python3 -c 'import json,sys
body = json.loads(sys.argv[1])
if "access_token" not in body:
    sys.exit("token request failed: " + body.get("error_description", body.get("error", "unknown")))
print(body["access_token"])' "$response"
