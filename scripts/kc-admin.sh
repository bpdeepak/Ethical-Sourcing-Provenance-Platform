#!/usr/bin/env bash
# Creates and deletes throwaway supplier logins in the esp realm (dev/smoke only).
# Usage: scripts/kc-admin.sh <compose|kind> create-supplier-user <username> <supplier-id>
#        scripts/kc-admin.sh <compose|kind> delete-user <username>
# The new user's password is demo1234, override with ESP_PASSWORD (same as get-token.sh).
set -euo pipefail

usage="usage: kc-admin.sh <compose|kind> create-supplier-user <username> <supplier-id> | delete-user <username>"
mode="${1:?$usage}"
action="${2:?$usage}"
user="${3:?$usage}"
here="$(cd "$(dirname "$0")" && pwd)"
export PATH="$here/../.tools/bin:$PATH"

# Runs inside the Keycloak container, which already holds KC_BOOTSTRAP_ADMIN_USERNAME/_PASSWORD, so no secret reaches the host.
admin_script='
set -eu
cfg="$(mktemp)"
trap "rm -f \"$cfg\"" EXIT
kcadm() { /opt/keycloak/bin/kcadm.sh "$@" --config "$cfg"; }
# kcadm reports progress on stderr too, so its output is shown only when it fails
quiet() { out="$("$@" 2>&1)" || { echo "$out" >&2; exit 1; }; }
export KC_CLI_PASSWORD="$KC_BOOTSTRAP_ADMIN_PASSWORD"
quiet kcadm config credentials --server http://localhost:8080 --realm master --user "$KC_BOOTSTRAP_ADMIN_USERNAME" </dev/null
case "$1" in
  create-supplier-user)
    quiet kcadm create users -r esp -f -
    quiet kcadm add-roles -r esp --uusername "$2" --rolename supplier </dev/null
    ;;
  delete-user)
    id="$(kcadm get users -r esp -q "username=$2" -q exact=true --fields id --format csv --noquotes </dev/null)"
    [ -z "$id" ] || quiet kcadm delete "users/$id" -r esp </dev/null
    ;;
esac
'

# in_keycloak <args...>: stdin is passed through
in_keycloak() {
  case "$mode" in
    compose) docker compose exec -T keycloak bash -c "$admin_script" kc-admin "$@" ;;
    kind) kubectl --context kind-esp -n esp exec -i deploy/keycloak -c keycloak -- bash -c "$admin_script" kc-admin "$@" ;;
    *) echo "$usage" >&2; exit 2 ;;
  esac
}

case "$action" in
  create-supplier-user)
    supplier="${4:?$usage}"
    ESP_PASSWORD="${ESP_PASSWORD:-demo1234}" jq -n --arg u "$user" --arg s "$supplier" \
      '{username: $u, email: $u, emailVerified: true, enabled: true, firstName: "Smoke", lastName: "Supplier",
        attributes: {supplier_id: [$s]}, credentials: [{type: "password", value: env.ESP_PASSWORD, temporary: false}]}' |
      in_keycloak create-supplier-user "$user"
    ;;
  delete-user) in_keycloak delete-user "$user" </dev/null ;;
  *) echo "$usage" >&2; exit 2 ;;
esac
