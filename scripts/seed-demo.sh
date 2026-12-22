#!/usr/bin/env bash
# Idempotent demo data: four certified suppliers (SUP-001..004) and a cotton -> yarn -> fabric -> garment chain
# built through the gateway, plus one open audit of SUP-002. Fixed requestIds make a rerun a series of replays.
# Usage: scripts/seed-demo.sh <api-base> <keycloak-base>
set -euo pipefail

api="${1:?usage: seed-demo.sh <api-base> <keycloak-base>}"
kc="${2:?usage: seed-demo.sh <api-base> <keycloak-base>}"
here="$(cd "$(dirname "$0")" && pwd)"

officer="$("$here/get-token.sh" officer@demo.esp "$kc")"

# need_id <value> <what>: jq prints "null" for a missing field, which would poison later URLs
need_id() { [[ -n "$1" && "$1" != null ]] || { echo "seed: expected an id for $2, got '$1'" >&2; exit 1; }; }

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

# ensure_supplier <id> <name> <email> <site> <site-kind> <lat> <lon> <cert-standard> <cert-number> <issuer> <materials-json> <user>
ensure_supplier() {
  local want="$1" name="$2" email="$3" site="$4" kind="$5" lat="$6" lon="$7" standard="$8" number="$9"
  local issuer="${10}" materials="${11}" user="${12}" id detail token cert from to
  token="$("$here/get-token.sh" "$user" "$kc")"

  id="$(req "$officer" GET "/api/suppliers?q=$(jq -rn --arg q "$name" '$q|@uri')" |
    jq -r --arg n "$name" '.content[] | select(.name == $n) | .id' | head -n1)"
  if [ -z "$id" ]; then
    id="$(req "$officer" POST /api/suppliers \
      "$(jq -n --arg n "$name" --arg e "$email" '{name: $n, country: "IN", contactEmail: $e}')" | jq -r .id)"
    need_id "$id" "supplier '$name'"
    echo "created supplier $id"
  fi
  if [ "$id" != "$want" ]; then
    echo "seed: '$name' has id $id but the demo realm user's supplier_id claim is $want." >&2
    echo "seed: reset the database (make down, then make up) and rerun." >&2
    return 1
  fi

  detail="$(req "$officer" GET "/api/suppliers/$id")"
  if [ "$(jq -r .status <<<"$detail")" = PENDING ]; then
    req "$officer" POST "/api/suppliers/$id/approve" >/dev/null
    echo "approved $id"
  fi
  if ! jq -e --arg s "$site" '.sites[] | select(.name == $s)' <<<"$detail" >/dev/null; then
    req "$officer" POST "/api/suppliers/$id/sites" \
      "$(jq -n --arg s "$site" --arg k "$kind" --argjson la "$lat" --argjson lo "$lon" \
        '{name: $s, kind: $k, latitude: $la, longitude: $lo}')" >/dev/null
    echo "added site $site"
  fi

  cert="$(req "$token" GET "/api/suppliers/$id/certificates" |
    jq -c --arg n "$number" '.[] | select(.certificateNumber == $n)' | head -n1)"
  if [ -z "$cert" ]; then
    from="$(date -u +%F)"
    to="$(date -u -d '+1 year' +%F)"
    cert="$(req "$token" POST "/api/suppliers/$id/certificates" "$(jq -n --arg s "$standard" --arg n "$number" \
      --arg i "$issuer" --argjson m "$materials" --arg f "$from" --arg t "$to" \
      '{standard: $s, certificateNumber: $n, issuer: $i, materials: $m, validFrom: $f, validTo: $t}')")"
    echo "submitted certificate $number"
  fi
  need_id "$(jq -r .id <<<"$cert")" "certificate $number"
  if [ "$(jq -r .status <<<"$cert")" = PENDING_VERIFICATION ]; then
    req "$officer" POST "/api/suppliers/$id/certificates/$(jq -r .id <<<"$cert")/verify" >/dev/null
    echo "verified certificate $number"
  fi
}

# Suppliers are created in this order so their ids match the realm users' supplier_id claims.
ensure_supplier SUP-001 "Green Valley Cotton Co-op" coop@greenvalley.example "Green Valley Farm" FARM 21.1458 79.0882 \
  FAIR_TRADE FT-DEMO-0001 "Fairtrade International" '["COTTON"]' supplier.cotton@demo.esp
ensure_supplier SUP-002 "Deccan Spinning Mills" mills@deccan.example "Deccan Spinning Mill" MILL 17.3850 78.4867 \
  GOTS GOTS-DEMO-0002 "Control Union" '["COTTON","YARN"]' supplier.spinning@demo.esp
ensure_supplier SUP-003 "Coastal Weavers" looms@coastal.example "Coastal Weaving Mill" MILL 13.0827 80.2707 \
  GOTS GOTS-DEMO-0003 "Control Union" '["YARN","FABRIC"]' supplier.weaving@demo.esp
ensure_supplier SUP-004 "Indigo Garments" factory@indigo.example "Indigo Garment Factory" FACTORY 12.9716 77.5946 \
  GOTS GOTS-DEMO-0004 "Control Union" '["FABRIC","GARMENT"]' supplier.garment@demo.esp

tok_1="$("$here/get-token.sh" supplier.cotton@demo.esp "$kc")"
tok_2="$("$here/get-token.sh" supplier.spinning@demo.esp "$kc")"
tok_3="$("$here/get-token.sh" supplier.weaving@demo.esp "$kc")"
tok_4="$("$here/get-token.sh" supplier.garment@demo.esp "$kc")"

# site_of <id>: the supplier's first site
site_of() { local id; id="$(req "$officer" GET "/api/suppliers/$1" | jq -r '.sites[0].id')"; need_id "$id" "a site of $1"; echo "$id"; }
site_1="$(site_of SUP-001)"
site_2="$(site_of SUP-002)"
site_3="$(site_of SUP-003)"
site_4="$(site_of SUP-004)"

# Fixed request ids (UUIDv5-style constants): a rerun replays every write instead of repeating it.
rid() { printf '5eed0000-0000-5000-8000-%012d' "$1"; }

# create <token> <req#> <site> <material> <qty> <unit>: prints the new asset id
create() {
  local id
  id="$(req "$1" POST /api/provenance/assets "$(jq -n --arg r "$(rid "$2")" --arg s "$3" --arg m "$4" --argjson q "$5" --arg u "$6" \
    '{requestId: $r, material: $m, quantity: $q, unit: $u, siteId: $s}')" | jq -r '.assets[0].id')"
  need_id "$id" "asset $4 (request $2)"
  echo "$id"
}
# move <token> <req#> <asset> <to> <site>: ships an asset
ship() {
  req "$1" POST "/api/provenance/assets/$3/shipments" "$(jq -n --arg r "$(rid "$2")" --arg t "$4" --arg s "$5" \
    '{requestId: $r, to: $t, siteId: $s}')" >/dev/null
}
# receive <token> <req#> <asset> <site>
receive() {
  req "$1" POST "/api/provenance/assets/$3/receipt" "$(jq -n --arg r "$(rid "$2")" --arg s "$4" \
    '{requestId: $r, siteId: $s}')" >/dev/null
}
# transform <token> <req#> <site> <inputs-json> <outputs-json>: prints the write result
transform() {
  req "$1" POST /api/provenance/transformations "$(jq -n --arg r "$(rid "$2")" --arg s "$3" --argjson i "$4" --argjson o "$5" \
    '{requestId: $r, siteId: $s, inputs: $i, outputs: $o}')"
}
output_of() {
  local id
  id="$(jq -r --arg m "$2" '.assets[] | select(.role == "OUTPUT" and .material == $m) | .id' <<<"$1" | head -n1)"
  need_id "$id" "$2 output"
  echo "$id"
}

cotton_a="$(create "$tok_1" 1 "$site_1" COTTON 500 kg)"
cotton_b="$(create "$tok_1" 2 "$site_1" COTTON 500 kg)"
ship "$tok_1" 3 "$cotton_a" SUP-002 "$site_1"
ship "$tok_1" 4 "$cotton_b" SUP-002 "$site_1"
receive "$tok_2" 5 "$cotton_a" "$site_2"
receive "$tok_2" 6 "$cotton_b" "$site_2"

spun="$(transform "$tok_2" 7 "$site_2" "$(jq -nc --arg a "$cotton_a" --arg b "$cotton_b" '[$a, $b]')" \
  '[{"material":"YARN","quantity":900,"unit":"kg"},{"material":"COTTON","quantity":40,"unit":"kg"}]')"
yarn="$(output_of "$spun" YARN)"
ship "$tok_2" 8 "$yarn" SUP-003 "$site_2"
receive "$tok_3" 9 "$yarn" "$site_3"

woven="$(transform "$tok_3" 10 "$site_3" "$(jq -nc --arg a "$yarn" '[$a]')" \
  '[{"material":"FABRIC","quantity":2000,"unit":"m"}]')"
fabric="$(output_of "$woven" FABRIC)"
ship "$tok_3" 11 "$fabric" SUP-004 "$site_3"
receive "$tok_4" 12 "$fabric" "$site_4"

sewn="$(transform "$tok_4" 13 "$site_4" "$(jq -nc --arg a "$fabric" '[$a]')" \
  '[{"material":"GARMENT","quantity":1200,"unit":"pcs"}]')"
garment="$(output_of "$sewn" GARMENT)"

# open_audits: LABOUR audits of SUP-002 that are not finished; filtered by status so old ones cannot fill the page
open_audits() {
  local status
  for status in SCHEDULED IN_PROGRESS; do
    req "$officer" GET "/api/compliance/audits?supplierId=SUP-002&status=$status&size=100" |
      jq -r '.content[] | select(.standard == "LABOUR") | .id' || return 1
  done
}

# schedule_audit <json-body>: compliance learns of a new supplier from events, so wait out "unknown-supplier"
schedule_audit() {
  local deadline=$((SECONDS + 30)) err
  until err="$(req "$officer" POST /api/compliance/audits "$1" 2>&1 >/dev/null)"; do
    if [[ "$err" != *unknown-supplier* ]] || ((SECONDS >= deadline)); then
      echo "$err" >&2
      return 1
    fi
    sleep 2
  done
}

existing="$(open_audits)"
if [ -z "$existing" ]; then
  auditor="$(req "$officer" GET /api/compliance/auditors |
    jq -r '.[] | select(.username == "auditor@demo.esp") | .id')"
  need_id "$auditor" "auditor@demo.esp"
  schedule_audit "$(jq -n --arg a "$auditor" --arg d "$(date -u -d '+14 days' +%F)" \
    '{supplierId: "SUP-002", standard: "LABOUR", scope: "Spinning mill labour practices", auditorId: $a, dueDate: $d}')"
  echo "scheduled a LABOUR audit of SUP-002"
fi

echo "seed done: SUP-001..SUP-004, garment $garment"
