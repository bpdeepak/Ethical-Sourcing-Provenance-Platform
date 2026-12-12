# Keycloak realm `esp`

`realm-esp.json` is imported on start (`start-dev --import-realm`) on Compose and kind.

- **Demo data only:** all users use the password `demo1234` (non-temporary). Never reuse this realm in production.
- **`esp-dev` is for dev and smoke tests only.** It is a public client with direct access grants (password grant),
  used by `scripts/get-token.sh`. The real browser client is `esp-spa` (authorization code + PKCE S256).
- `supplier_id` is declared in the realm user profile; Keycloak 26 drops undeclared custom attributes.
