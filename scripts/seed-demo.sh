#!/usr/bin/env bash
# Idempotent demo data: an approved, certified cotton supplier (SUP-001) via the gateway.
# Usage: scripts/seed-demo.sh <api-base> <keycloak-base>
set -euo pipefail

api="${1:?usage: seed-demo.sh <api-base> <keycloak-base>}"
kc="${2:?usage: seed-demo.sh <api-base> <keycloak-base>}"
here="$(cd "$(dirname "$0")" && pwd)"

name="Green Valley Cotton Co-op"
cert_number="FT-DEMO-0001"
site_name="Green Valley Farm"

officer="$("$here/get-token.sh" officer@demo.esp "$kc")"
supplier="$("$here/get-token.sh" supplier.cotton@demo.esp "$kc")"

# req <token> <method> <path> [json-body]; prints the body, fails on non-2xx
req() {
  local token="$1" method="$2" path="$3" body="${4:-}" out status
  local args=(-sS -w '\n%{http_code}' -X "$method" -H "Authorization: Bearer $token")
  [ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
  out="$(curl "${args[@]}" "$api$path")"
  status="${out##*$'\n'}"
  if [[ ! "$status" =~ ^2 ]]; then
    echo "seed: $method $path -> $status: ${out%$'\n'*}" >&2
    return 1
  fi
  printf '%s' "${out%$'\n'*}"
}

id="$(req "$officer" GET "/api/suppliers?q=$(jq -rn --arg q "$name" '$q|@uri')" |
  jq -r --arg n "$name" '.content[] | select(.name == $n) | .id' | head -n1)"

if [ -z "$id" ]; then
  id="$(req "$officer" POST /api/suppliers \
    "$(jq -n --arg n "$name" '{name: $n, country: "IN", contactEmail: "coop@greenvalley.example"}')" | jq -r .id)"
  echo "created supplier $id"
fi
if [ "$id" != "SUP-001" ]; then
  echo "seed: '$name' has id $id but the demo realm user's supplier_id claim is SUP-001." >&2
  echo "seed: reset the database (make down, then make up) and rerun." >&2
  exit 1
fi

detail="$(req "$officer" GET "/api/suppliers/$id")"
if [ "$(jq -r .status <<<"$detail")" = PENDING ]; then
  req "$officer" POST "/api/suppliers/$id/approve" >/dev/null
  echo "approved $id"
fi
if ! jq -e --arg s "$site_name" '.sites[] | select(.name == $s)' <<<"$detail" >/dev/null; then
  req "$officer" POST "/api/suppliers/$id/sites" \
    "$(jq -n --arg s "$site_name" '{name: $s, kind: "FARM", latitude: 21.1458, longitude: 79.0882}')" >/dev/null
  echo "added site $site_name"
fi

cert="$(req "$supplier" GET "/api/suppliers/$id/certificates" |
  jq -c --arg n "$cert_number" '.[] | select(.certificateNumber == $n)' | head -n1)"
if [ -z "$cert" ]; then
  from="$(date -u +%F)"
  to="$(date -u -d '+1 year' +%F)"
  cert="$(req "$supplier" POST "/api/suppliers/$id/certificates" "$(jq -n --arg n "$cert_number" --arg f "$from" --arg t "$to" \
    '{standard: "FAIR_TRADE", certificateNumber: $n, issuer: "Fairtrade International", materials: ["COTTON"], validFrom: $f, validTo: $t}')")"
  echo "submitted certificate $cert_number"
fi
if [ "$(jq -r .status <<<"$cert")" = PENDING_VERIFICATION ]; then
  req "$officer" POST "/api/suppliers/$id/certificates/$(jq -r .id <<<"$cert")/verify" >/dev/null
  echo "verified certificate $cert_number"
fi
echo "seed done: $id"
