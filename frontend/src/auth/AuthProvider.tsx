import { useEffect, useRef, useState, type ReactNode } from "react";
import { AuthProvider as OidcProvider, useAuth } from "react-oidc-context";
import { setAccessTokenSource } from "@/api/client";
import { oidcSettings } from "./oidcSettings";

export function Gate({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const started = useRef(false);
  const token = auth.user?.access_token;

  // Set during render so children's first effects (which fetch) already see the token.
  setAccessTokenSource(() => token);

  // One handler for the whole app: several useSession callers must not each redirect.
  const { events, signinRedirect } = auth;
  useEffect(
    () =>
      events.addSilentRenewError(() => {
        const { pathname, search, hash } = window.location;
        void signinRedirect({ state: { returnTo: pathname + search + hash } });
      }),
    [events, signinRedirect],
  );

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
