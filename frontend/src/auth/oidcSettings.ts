import { InMemoryWebStorage, WebStorageStateStore, type User } from "oidc-client-ts";
import { loadConfig } from "@/config";

/** Only same-origin paths are honoured; anything else lands on "/", which redirects to the role's home. */
export function safeReturnTo(state: unknown) {
  const value = (state as { returnTo?: unknown } | undefined)?.returnTo;
  return typeof value === "string" && value.startsWith("/") && !value.startsWith("//")
    ? value
    : "/";
}

export function onSigninCallback(user: User | undefined) {
  window.history.replaceState({}, document.title, safeReturnTo(user?.state));
}

export function oidcSettings() {
  const { authority, clientId } = loadConfig();
  const origin = window.location.origin;
  return {
    authority,
    client_id: clientId,
    redirect_uri: `${origin}/`,
    post_logout_redirect_uri: `${origin}/`,
    response_type: "code",
    scope: "openid profile email",
    automaticSilentRenew: true,
    // Tokens stay out of web storage; a reload signs in again through the Keycloak session.
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    // The library defaults state to localStorage; keep the PKCE verifier tab-scoped.
    stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
    onSigninCallback,
  };
}
