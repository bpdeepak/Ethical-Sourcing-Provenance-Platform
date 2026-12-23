import { useMemo } from "react";
import { useAuth } from "react-oidc-context";
import { decodeJwtPayload, rolesFromToken, type SessionUser } from "./roles";

export type { Role, SessionUser } from "./roles";

export function useSession(): { user: SessionUser; signOut: () => void } {
  const auth = useAuth();
  const { signoutRedirect } = auth;
  const token = auth.user?.access_token;
  const profile = auth.user?.profile;

  const user = useMemo<SessionUser>(() => {
    if (!token) throw new Error("useSession needs a signed-in user");
    const claims = decodeJwtPayload(token);
    const id = typeof claims.sub === "string" ? claims.sub : "";
    const supplierId = typeof claims.supplier_id === "string" ? claims.supplier_id : null;
    const name = profile?.name ?? profile?.preferred_username ?? profile?.email ?? "Signed in";
    return { id, name, roles: rolesFromToken(claims), supplierId };
  }, [token, profile]);

  return { user, signOut: () => void signoutRedirect() };
}
