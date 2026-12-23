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

# kafka_cli <script> <args...>: runs one of the broker's own CLI tools; stdin is passed through.
kafka_cli() {
  local tool="/opt/kafka/bin/$1"
  shift
  if [ "$mode" = compose ]; then
    docker compose exec -T kafka "$tool" --bootstrap-server localhost:9092 "$@"
  else
    local pod
    pod="$(kubectl --context kind-esp -n esp get pod -l strimzi.io/cluster=kafka,strimzi.io/kind=Kafka \
      -o jsonpath='{.items[0].metadata.name}')"
    kubectl --context kind-esp -n esp exec -i "$pod" -c kafka -- "$tool" --bootstrap-server localhost:9092 "$@"
  fi
}
# consume <topic> [max-messages] [idle-ms]: reads the topic from the start; the idle timeout covers a slow first poll.
consume() {
  kafka_cli kafka-console-consumer.sh --topic "$1" --from-beginning --max-messages "${2:-50}" \
    --timeout-ms "${3:-15000}" </dev/null 2>/dev/null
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

# Compliance: a throwaway supplier over-reports a yield, fails an audit and is banned; demo data stays clean.
# send <token> <method> <path> [json-body]: sets $status and $body
send() {
  local out args=(-X "$2" -H "Authorization: Bearer $1")
  [ -n "${4:-}" ] && args+=(-H 'Content-Type: application/json' -d "$4")
  out="$(call "${args[@]}" "$api$3")"
  status="$(tail -n2 <<<"$out" | head -n1)"
  body="$(head -n -2 <<<"$out")"
}
# field <jq-path>: a value of the last $body, empty when missing
field() { jq -r "$1 // empty" <<<"$body" 2>/dev/null || true; }
# wait_for <token> <path> <jq-condition>: polls a GET for up to 30 s; $status and $body hold the last answer
wait_for() {
  local deadline=$((SECONDS + 30))
  while :; do
    send "$1" GET "$2"
    [ "$status" = 200 ] && jq -e "$3" <<<"$body" >/dev/null 2>&1 && return 0
    ((SECONDS < deadline)) || return 1
    sleep 1
  done
}
uuid() { cat /proc/sys/kernel/random/uuid; }

run="$(uuid)"
token="$("$here/get-token.sh" officer@demo.esp "$kc")"
auditor_token="$("$here/get-token.sh" auditor@demo.esp "$kc")"

send "$token" GET /api/compliance/rules
check "officer reads 4 rules (got $status)" \
  "$([ "$status" = 200 ] && jq -e 'length == 4' <<<"$body" >/dev/null; echo $?)"
send "$token" GET /api/compliance/rule-types
check "officer reads 4 rule types (got $status)" \
  "$([ "$status" = 200 ] && jq -e 'length == 4' <<<"$body" >/dev/null; echo $?)"

# poll <command...>: retries for up to 30 s
poll() {
  local deadline=$((SECONDS + 30))
  until "$@"; do
    ((SECONDS < deadline)) || return 1
    sleep 1
  done
}

stream_pid=""
smoke_user=""
stream_out="$(mktemp)"
cleanup() {
  [ -z "$stream_pid" ] || kill "$stream_pid" 2>/dev/null || true
  rm -f "$stream_out"
  [ -z "$smoke_user" ] || "$here/kc-admin.sh" "$mode" delete-user "$smoke_user" ||
    echo "smoke: could not delete $smoke_user" >&2
}
trap cleanup EXIT

# The officer's live stream stays open across the whole chain; the header is read from a file so the token is not in ps.
curl -sSN --max-time 600 -o "$stream_out" -H @<(printf 'Authorization: Bearer %s\n' "$token") \
  "$api/api/notifications/stream" &
stream_pid=$!
stream_opened=$SECONDS
# stream_has <jq-condition>: some event so far matches; $s is this run's supplier, $a its ban alert
stream_has() {
  sed -n 's/^data://p' "$stream_out" |
    jq -se --arg s "${supplier:-}" --arg a "${ban_alert:-}" "any(.[]; $1)" >/dev/null 2>&1
}
check "officer's notification stream opens with sync" "$(poll stream_has '.unread != null'; echo $?)"

send "$token" POST /api/suppliers \
  "$(jq -n --arg n "Smoke $run" --arg e "smoke-$run@example.com" '{name: $n, country: "IN", contactEmail: $e}')"
supplier="$(field .id)"
check "officer registers a throwaway supplier (got $status, ${supplier:-no id})" "$([ -n "$supplier" ]; echo $?)"
send "$token" POST "/api/suppliers/$supplier/approve"
check "officer approves $supplier (got $status)" "$([[ "$status" = 2* ]]; echo $?)"
send "$token" POST "/api/suppliers/$supplier/sites" '{"name":"Smoke Mill","kind":"MILL","latitude":17.385,"longitude":78.4867}'
check "officer adds a site to $supplier (got $status)" "$([[ "$status" = 2* ]]; echo $?)"
send "$token" GET "/api/suppliers/$supplier"
site="$(field '.sites[0].id')"
check "$supplier starts with trust 70 (got $(field .trustScore))" "$([ "$(field .trustScore)" = 70 ]; echo $?)"

smoke_user="smoke-$run@demo.esp"
created=0
"$here/kc-admin.sh" "$mode" create-supplier-user "$smoke_user" "$supplier" || created=1
check "a login for $supplier is created in Keycloak" "$created"
smoke_token="$("$here/get-token.sh" "$smoke_user" "$kc" || true)"

send "$smoke_token" POST "/api/suppliers/$supplier/certificates" "$(jq -n --arg n "SMOKE-$run" \
  --arg f "$(date -u +%F)" --arg t "$(date -u -d '+1 year' +%F)" \
  '{standard: "GOTS", certificateNumber: $n, issuer: "Smoke Issuer", materials: ["COTTON", "YARN"], validFrom: $f, validTo: $t}')"
cert="$(field .id)"
send "$token" POST "/api/suppliers/$supplier/certificates/$cert/verify"
check "$supplier has a verified certificate (got $status)" "$([[ "$status" = 2* ]]; echo $?)"

send "$smoke_token" POST /api/provenance/assets "$(jq -n --arg r "$(uuid)" --arg s "$site" \
  '{requestId: $r, material: "COTTON", quantity: 100, unit: "kg", siteId: $s}')"
cotton="$(field '.assets[0].id')"
send "$smoke_token" POST /api/provenance/transformations "$(jq -n --arg r "$(uuid)" --arg s "$site" --arg c "$cotton" \
  '{requestId: $r, siteId: $s, inputs: [$c], outputs: [{material: "YARN", quantity: 120, unit: "kg"}]}')"
check "$supplier turns 100 kg COTTON into 120 kg YARN (got $status)" "$([[ "$status" = 2* ]]; echo $?)"

# alert_open <rule-type>: waits for an OPEN alert of that type for the throwaway supplier
alert_open() {
  wait_for "$token" "/api/compliance/alerts?supplierId=$supplier&status=OPEN" ".content | any(.ruleType == \"$1\")"
}
check "the yield raises an OPEN YIELD_EXCEEDED alert" "$(alert_open YIELD_EXCEEDED; echo $?)"
# Must settle before the audit closes, so each trust step is proven on its own.
reached=0
wait_for "$token" "/api/suppliers/$supplier" '.trustScore == 65' || reached=1
check "the yield violation lowers trust to 65 (got $(field .trustScore))" "$reached"

send "$token" GET /api/compliance/auditors
auditor="$(field '.[] | select(.username == "auditor@demo.esp") | .id')"
send "$token" POST /api/compliance/audits "$(jq -n --arg s "$supplier" --arg a "$auditor" --arg d "$(date -u -d '+14 days' +%F)" \
  '{supplierId: $s, standard: "LABOUR", scope: "Smoke audit", auditorId: $a, dueDate: $d}')"
audit="$(field .id)"
check "officer schedules a LABOUR audit of $supplier (got $status)" "$([ "$status" = 201 ]; echo $?)"
send "$auditor_token" POST "/api/compliance/audits/$audit/start"
check "auditor starts the audit (got $status)" "$([ "$status" = 200 ]; echo $?)"
for severity in CRITICAL MAJOR; do
  send "$auditor_token" POST "/api/compliance/audits/$audit/findings" "$(jq -n --arg v "$severity" \
    '{category: "LABOUR", severity: $v, description: "Smoke finding"}')"
  check "auditor adds a $severity finding (got $status)" "$([ "$status" = 201 ]; echo $?)"
done
check "the officer's stream receives ALERT_RAISED for $supplier" \
  "$(poll stream_has '.kind == "ALERT_RAISED" and .supplierId == $s'; echo $?)"
# Past 15 s, where a proxy's default request timeout would have cut the stream; the ban below must still arrive.
while ((SECONDS - stream_opened <= 16)); do sleep 1; done
send "$auditor_token" POST "/api/compliance/audits/$audit/close" '{"outcome":"FAILED","summary":"Smoke audit failed"}'
check "auditor closes the audit as FAILED (got $status)" \
  "$([ "$status" = 200 ] && [ "$(field .outcome)" = FAILED ]; echo $?)"

reached=0
wait_for "$token" "/api/suppliers/$supplier" '.trustScore == 30 and .status == "BANNED"' || reached=1
check "the failed audit lowers trust to 30 and bans $supplier (got $(field .trustScore), $(field .status))" "$reached"
check "compliance raises an OPEN TRUST_SCORE_BELOW alert" "$(alert_open TRUST_SCORE_BELOW; echo $?)"
check "compliance raises an OPEN SUPPLIER_BANNED alert" "$(alert_open SUPPLIER_BANNED; echo $?)"

# Notifications, email and the action log for the chain above
send "$token" GET "/api/compliance/alerts?supplierId=$supplier&status=OPEN"
ban_alert="$(field '.content[] | select(.ruleType == "SUPPLIER_BANNED") | .id')"
ban_title="$(field '.content[] | select(.ruleType == "SUPPLIER_BANNED") | .title')"
check "the officer's stream delivers the ban alert $((SECONDS - stream_opened)) s after opening" \
  "$(poll stream_has '.kind == "ALERT_RAISED" and .subjectId == $a' && kill -0 "$stream_pid"; echo $?)"

reached=0
wait_for "$auditor_token" "/api/notifications?size=100" \
  ".content | any(.kind == \"AUDIT_ASSIGNED\" and .subjectId == \"$audit\")" || reached=1
check "the auditor's inbox has AUDIT_ASSIGNED for the audit (got $status)" "$reached"
reached=0
wait_for "$smoke_token" "/api/notifications?size=100" \
  ".content | any(.kind == \"AUDIT_CLOSED\" and .subjectId == \"$audit\")
    and any(.kind == \"SUPPLIER_BANNED\" and .supplierId == \"$supplier\")" || reached=1
check "the supplier's inbox has AUDIT_CLOSED and SUPPLIER_BANNED (got $status)" "$reached"
check "the supplier's inbox has no ALERT_RAISED" \
  "$(jq -e '.page.totalElements <= 100 and (.content | length > 0 and all(.kind != "ALERT_RAISED"))' \
    <<<"$body" >/dev/null; echo $?)"

# mailpit_get <path>: Mailpit's API, read from inside its container
mailpit_get() {
  local url="http://127.0.0.1:8025$1"
  if [ "$mode" = compose ]; then
    docker compose exec -T mailpit wget -qO- "$url" </dev/null
  else
    kubectl --context kind-esp -n esp exec deploy/mailpit -- wget -qO- "$url" </dev/null
  fi
}
officer_mailed() {
  local query
  query="$(jq -rn --arg q "to:officer@demo.esp \"$supplier\"" '$q | @uri')"
  mailpit_get "/api/v1/search?query=$query" |
    jq -e --arg t "$ban_title" '.messages | any(.Subject == $t)' >/dev/null 2>&1
}
check "Mailpit has the officer's email about SUPPLIER_BANNED for $supplier" \
  "$([ -n "$ban_title" ] && poll officer_mailed; echo $?)"

# The token goes in on stdin, not as an argument
officer="$(jq -rR 'split(".")[1] | gsub("-"; "+") | gsub("_"; "/") | @base64d | fromjson | .sub' <<<"$token")"
reached=0
wait_for "$token" "/api/actions?action=audit.close&subjectId=$audit" \
  ".content | any(.actorId == \"$auditor\")" || reached=1
check "the action log has audit.close by the auditor (got $status)" "$reached"
reached=0
wait_for "$token" "/api/actions?action=supplier.approve&subjectId=$supplier" \
  ".content | any(.actorId == \"$officer\")" || reached=1
check "the action log has supplier.approve by the officer (got $status)" "$reached"
send "$smoke_token" GET /api/actions
check "supplier reading the action log -> 403 (got $status)" "$([ "$status" = 403 ]; echo $?)"

# The run id marks the message, so an earlier run's dead letter cannot satisfy the check.
poison="smoke-poison-$run"
produced=0
kafka_cli kafka-console-producer.sh --topic supplier.events.v1 <<<"$poison" >/dev/null || produced=1
check "a malformed message is produced on supplier.events.v1" "$produced"
dead_lettered=1
deadline=$((SECONDS + 30))
while [ "$dead_lettered" -ne 0 ] && ((SECONDS < deadline)); do
  messages="$(consume supplier.events.v1.compliance-service-dlt 10000 5000 || true)"
  grep -qF "$poison" <<<"$messages" && dead_lettered=0
done
check "the malformed message lands on supplier.events.v1.compliance-service-dlt" "$dead_lettered"

[ "$failures" -eq 0 ] || { echo "$failures check(s) failed"; exit 1; }
echo "smoke passed"
