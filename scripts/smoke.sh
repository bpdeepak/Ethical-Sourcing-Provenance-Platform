#!/usr/bin/env bash
# End-to-end check of the running stack. Usage: scripts/smoke.sh <api-base> <keycloak-base>
set -euo pipefail

api="${1:?usage: smoke.sh <api-base> <keycloak-base>}"
kc="${2:?usage: smoke.sh <api-base> <keycloak-base>}"
here="$(cd "$(dirname "$0")" && pwd)"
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

[ "$failures" -eq 0 ] || { echo "$failures check(s) failed"; exit 1; }
echo "smoke passed"
