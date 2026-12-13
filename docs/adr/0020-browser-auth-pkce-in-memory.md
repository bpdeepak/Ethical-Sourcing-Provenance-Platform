# 0020. Browser sign-in uses PKCE with tokens in memory

Date: 2026-12-13
Status: accepted

## Context

The SPA is a public client, so it holds no secret. Anything it stores can be read by script running in the
page, so a stolen token is the main risk. The roles and the `supplier_id` claim come from
[Keycloak](0003-keycloak-identity-provider.md) tokens that the gateway already validates.

## Decision

`oidc-client-ts` with `react-oidc-context`, authorization code flow with PKCE (S256) against the public client
`esp-spa`.

- **Tokens in memory.** The user store is an `InMemoryWebStorage`, so access and refresh tokens never reach
  `localStorage` or `sessionStorage`. Only the PKCE state needed for the redirect round trip lives in
  `sessionStorage`; `stateStore` is set explicitly because the library defaults it to `localStorage`.
- **Silent renew.** `automaticSilentRenew` refreshes the access token with the refresh token before it expires,
  so an open form keeps working.
- **Renew failure.** If renewal fails, the app signs the user in again and returns them to the same route
  (the return path is kept in the sign-in state and only same-origin paths are honoured).
- **Reload.** A reload drops the in-memory tokens and signs in again. Keycloak's session cookie answers the
  redirect, so a signed-in user sees a brief redirect and no login form.
- **Only the theme is stored** in `localStorage`.

## Alternatives

- **`keycloak-js`.** Same flow, but ties the app to one vendor's adapter.
- **Tokens in `localStorage`.** Survives reloads without a redirect, and is readable by any injected script.
- **Backend for frontend.** The gateway would keep the tokens and give the browser an `HttpOnly` session
  cookie. This is the strongest answer to token theft by XSS and the intended hardening path for phase 7. It
  was not chosen now because it rewrites the gateway's auth model (JWT resource server today, session and
  token relay then), adds session state to a stateless edge, and needs CSRF protection, all for a phase
  about screens.

## Consequences

- Good: standard OIDC, nothing Keycloak-specific in the app, no token in persistent storage.
- Good: the gateway and services are unchanged.
- Bad: a script injected into the page can still use the in-memory token while the page is open. Memory only
  removes the persistent copy.
- Bad: every reload costs a redirect round trip, and a second tab signs in on its own.
- Next: phase 7 replaces this with a BFF if the threat model asks for it.
