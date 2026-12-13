import { useEffect, useMemo } from "react";
import { useAuth } from "react-oidc-context";
import { decodeJwtPayload, rolesFromToken, type SessionUser } from "./roles";

export type { Role, SessionUser } from "./roles";

export function useSession(): { user: SessionUser; signOut: () => void } {
  const auth = useAuth();
  const { events, signinRedirect, signoutRedirect } = auth;
  const token = auth.user?.access_token;
  const profile = auth.user?.profile;

  // A failed renew means the session is gone; sign in again and come back to this route.
  useEffect(
    () =>
      events.addSilentRenewError(() => {
        const { pathname, search, hash } = window.location;
        void signinRedirect({ state: { returnTo: pathname + search + hash } });
      }),
    [events, signinRedirect],
  );

  const user = useMemo<SessionUser>(() => {
    if (!token) throw new Error("useSession needs a signed-in user");
    const claims = decodeJwtPayload(token);
    const supplierId = typeof claims.supplier_id === "string" ? claims.supplier_id : null;
    const name = profile?.name ?? profile?.preferred_username ?? profile?.email ?? "Signed in";
    return { name, roles: rolesFromToken(claims), supplierId };
  }, [token, profile]);

  return { user, signOut: () => void signoutRedirect() };
}
