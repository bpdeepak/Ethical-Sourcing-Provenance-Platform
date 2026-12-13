import { InMemoryWebStorage, WebStorageStateStore, type User } from "oidc-client-ts";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { AuthProvider as OidcProvider, useAuth } from "react-oidc-context";
import { setAccessTokenSource } from "@/api/client";
import { loadConfig } from "@/config";

function safeReturnTo(state: unknown) {
  const value = (state as { returnTo?: unknown } | undefined)?.returnTo;
  return typeof value === "string" && value.startsWith("/") && !value.startsWith("//")
    ? value
    : "/";
}

function oidcSettings() {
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
    onSigninCallback: (user: User | undefined) => {
      window.history.replaceState({}, document.title, safeReturnTo(user?.state));
    },
  };
}

function Gate({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const started = useRef(false);
  const token = auth.user?.access_token;

  // Set during render so children's first effects (which fetch) already see the token.
  setAccessTokenSource(() => token);

  useEffect(() => {
    if (auth.isLoading || auth.isAuthenticated || auth.error || started.current) return;
    started.current = true;
    const { pathname, search, hash } = window.location;
    void auth.signinRedirect({ state: { returnTo: pathname + search + hash } });
  }, [auth]);

  if (auth.error) {
    return (
      <main className="grid min-h-screen place-items-center p-6">
        <div className="max-w-sm space-y-3">
          <h1 className="text-lg font-medium">Sign-in did not finish</h1>
          <p className="text-text-2">{auth.error.message}</p>
          <button
            type="button"
            className="h-(--control-h) rounded-control bg-accent px-4 font-medium text-on-accent"
            onClick={() => window.location.assign("/")}
          >
            Try again
          </button>
        </div>
      </main>
    );
  }
  if (!auth.isAuthenticated) {
    return (
      <main className="grid min-h-screen place-items-center p-6 text-text-2">Signing you in</main>
    );
  }
  return children;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [settings] = useState(oidcSettings);
  return (
    <OidcProvider {...settings}>
      <Gate>{children}</Gate>
    </OidcProvider>
  );
}
