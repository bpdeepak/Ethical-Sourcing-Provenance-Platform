#!/usr/bin/env bash
# End-to-end check of the running stack. Usage: scripts/smoke.sh <api-base> <keycloak-base> <compose|kind> [frontend-base]
# frontend-base defaults to api-base (kind serves both on one origin).
set -euo pipefail

usage="usage: smoke.sh <api-base> <keycloak-base> <compose|kind> [frontend-base]"
api="${1:?$usage}"
kc="${2:?$usage}"
mode="${3:?$usage}"
frontend="${4:-$api}"
case "$mode" in compose | kind) ;; *) echo "$usage" >&2; exit 2 ;; esac
here="$(cd "$(dirname "$0")" && pwd)"
export PATH="$here/../.tools/bin:$PATH"
failures=0

# check <description> <exit-status>
check() {
  if [ "$2" -eq 0 ]; then echo "OK   $1"; else echo "FAIL $1"; failures=$((failures + 1)); fi
}

# Prints status, content type, then the body (one per line start); extra args go to curl.
call() {
  curl -sS -w '\n%{http_code}\n%{content_type}' "$@" || true
}

code="$(curl -sS -o /dev/null -w '%{http_code}' "$api/actuator/health/readiness" || true)"
check "gateway readiness is 200 (got $code)" "$([ "$code" = 200 ]; echo $?)"

out="$(curl -sS -w '\n%{http_code}' "$frontend/" || true)"
status="$(tail -n1 <<<"$out")"
check "frontend GET / serves the app shell (got $status)" \
  "$([ "$status" = 200 ] && grep -q '<div id="root">' <<<"$out"; echo $?)"

# Same authority the browser must use; Keycloak's base is the host part of it.
out="$(curl -sS "$frontend/config.js" || true)"
check "frontend /config.js points at the realm on $kc" \
  "$(grep -qF "authority: \"$kc/realms/esp\"" <<<"$out"; echo $?)"

out="$(call "$api/api/suppliers/me")"
ctype="$(tail -n1 <<<"$out")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "no token -> 401 problem+json (got $status, $ctype)" \
  "$([ "$status" = 401 ] && [[ "$ctype" == application/problem+json* ]]; echo $?)"

token="$("$here/get-token.sh" supplier.cotton@demo.esp "$kc")"
out="$(call -H "Authorization: Bearer $token" "$api/api/suppliers/me")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "supplier token -> 200 with SUP-001 (got $status)" \
  "$([ "$status" = 200 ] && grep -q '"supplierId":"SUP-001"' <<<"$out"; echo $?)"

token="$("$here/get-token.sh" officer@demo.esp "$kc")"
out="$(call -H "Authorization: Bearer $token" "$api/api/suppliers/me")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "officer token -> 200 with null supplierId (got $status)" \
  "$([ "$status" = 200 ] && grep -q '"supplierId":null' <<<"$out"; echo $?)"

seeded=0
"$here/seed-demo.sh" "$api" "$kc" >/dev/null || seeded=1
check "demo seed is idempotent and succeeds" "$seeded"

out="$(call -H "Authorization: Bearer $token" "$api/api/suppliers/SUP-001")"
status="$(tail -n2 <<<"$out" | head -n1)"
body="$(head -n -2 <<<"$out")"
check "officer reads SUP-001: APPROVED with a site (got $status)" \
  "$([ "$status" = 200 ] && jq -e '.status == "APPROVED" and (.sites | length) >= 1' <<<"$body" >/dev/null; echo $?)"

supplier_token="$("$here/get-token.sh" supplier.cotton@demo.esp "$kc")"
out="$(call -H "Authorization: Bearer $supplier_token" "$api/api/suppliers/SUP-002")"
ctype="$(tail -n1 <<<"$out")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "supplier token on SUP-002 -> 403 problem+json (got $status, $ctype)" \
  "$([ "$status" = 403 ] && [[ "$ctype" == application/problem+json* ]]; echo $?)"

out="$(call -H "Authorization: Bearer $token" "$api/api/suppliers/SUP-001/eligibility?material=COTTON")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "officer eligibility for COTTON is eligible (got $status)" \
  "$([ "$status" = 200 ] && grep -q '"eligible":true' <<<"$out"; echo $?)"

# consume <topic>: reads the topic from the start with the broker's own CLI; timeout covers a slow first poll.
consume() {
  if [ "$mode" = compose ]; then
    docker compose exec -T kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
      --topic "$1" --from-beginning --max-messages 50 --timeout-ms 15000 2>/dev/null
  else
    local pod
    pod="$(kubectl --context kind-esp -n esp get pod -l strimzi.io/cluster=kafka,strimzi.io/kind=Kafka \
      -o jsonpath='{.items[0].metadata.name}')"
    kubectl --context kind-esp -n esp exec "$pod" -c kafka -- /opt/kafka/bin/kafka-console-consumer.sh \
      --bootstrap-server localhost:9092 --topic "$1" \
      --from-beginning --max-messages 50 --timeout-ms 15000 2>/dev/null
  fi
}
messages="$(consume supplier.events.v1 || true)"
check "supplier.SupplierApproved is on supplier.events.v1" \
  "$(grep -q 'supplier.SupplierApproved' <<<"$messages"; echo $?)"

# Provenance: the seed built SUP-001 cotton -> SUP-002 yarn -> SUP-003 fabric -> SUP-004 garment.
out="$(call -H "Authorization: Bearer $token" "$api/api/provenance/assets?material=GARMENT")"
status="$(tail -n2 <<<"$out" | head -n1)"
garment="$(head -n -2 <<<"$out" | jq -r '.content[0].id // empty' 2>/dev/null || true)"
check "officer lists the seeded GARMENT asset (got $status)" "$([ "$status" = 200 ] && [ -n "$garment" ]; echo $?)"

out="$(call -H "Authorization: Bearer $token" "$api/api/provenance/assets/$garment/trace?direction=back")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "officer back trace from the garment reaches both cotton batches (got $status)" \
  "$([ "$status" = 200 ] && head -n -2 <<<"$out" |
    jq -e '[.nodes[] | select(.material == "COTTON" and .quantity == 500)] | length == 2' >/dev/null; echo $?)"

out="$(call -H "Authorization: Bearer $token" "$api/api/provenance/assets/$garment/verify")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "verify on the garment -> valid: true (got $status)" \
  "$([ "$status" = 200 ] && head -n -2 <<<"$out" | jq -e '.valid == true' >/dev/null; echo $?)"

site_1="$(call -H "Authorization: Bearer $token" "$api/api/suppliers/SUP-001" | head -n -2 | jq -r '.sites[0].id // empty')"
silk="$(jq -n --arg r "$(cat /proc/sys/kernel/random/uuid)" --arg s "$site_1" \
  '{requestId: $r, material: "SILK", quantity: 10, unit: "kg", siteId: $s}')"
out="$(call -X POST -H "Authorization: Bearer $supplier_token" -H 'Content-Type: application/json' -d "$silk" \
  "$api/api/provenance/assets")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "SUP-001 creating SILK -> 422 NO_VALID_CERTIFICATE_FOR_MATERIAL (got $status)" \
  "$([ "$status" = 422 ] && grep -q 'NO_VALID_CERTIFICATE_FOR_MATERIAL' <<<"$out"; echo $?)"

spinning_token="$("$here/get-token.sh" supplier.spinning@demo.esp "$kc")"
out="$(call -H "Authorization: Bearer $spinning_token" "$api/api/provenance/assets/$garment/trace?direction=forward")"
status="$(tail -n2 <<<"$out" | head -n1)"
check "supplier forward trace -> 403 (got $status)" "$([ "$status" = 403 ]; echo $?)"

messages="$(consume provenance.events.v1 || true)"
check "provenance.LedgerEventRecorded is on provenance.events.v1" \
  "$(grep -q 'provenance.LedgerEventRecorded' <<<"$messages"; echo $?)"

[ "$failures" -eq 0 ] || { echo "$failures check(s) failed"; exit 1; }
echo "smoke passed"
