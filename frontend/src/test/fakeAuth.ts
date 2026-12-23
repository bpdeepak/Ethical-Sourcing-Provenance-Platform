import { vi } from "vitest";

function b64url(value: unknown) {
  return btoa(JSON.stringify(value)).replace(/=+$/, "").replace(/\+/g, "-").replace(/\//g, "_");
}

export function fakeJwt(claims: Record<string, unknown>) {
  return `${b64url({ alg: "none" })}.${b64url(claims)}.sig`;
}

export type FakeAuthOptions = { roles: string[]; supplierId?: string; name?: string; id?: string };

/** Shape of the parts of react-oidc-context's useAuth() the app reads. */
export function makeAuth({ roles, supplierId, name = "Asha Rao", id = "u-1" }: FakeAuthOptions) {
  const claims: Record<string, unknown> = {
    sub: id,
    realm_access: { roles: [...roles, "offline_access", "uma_authorization"] },
  };
  if (supplierId) claims.supplier_id = supplierId;
  const renewErrorHandlers: Array<(e: Error) => void> = [];
  return {
    isLoading: false,
    isAuthenticated: true,
    user: {
      access_token: fakeJwt(claims),
      profile: { sub: id, name, email: "asha@demo.esp" },
    },
    events: {
      addSilentRenewError: vi.fn((h: (e: Error) => void) => {
        renewErrorHandlers.push(h);
        return () => {};
      }),
    },
    signinRedirect: vi.fn(),
    signoutRedirect: vi.fn(),
    renewErrorHandlers,
  };
}
