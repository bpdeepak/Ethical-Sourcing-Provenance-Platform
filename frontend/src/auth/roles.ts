export type Role = "officer" | "supplier" | "auditor";

const ROLES: readonly Role[] = ["officer", "supplier", "auditor"];

export type SessionUser = { id: string; name: string; roles: Role[]; supplierId: string | null };

/** Home route for the role, or null when the token carries none of ours. */
export function landingFor(roles: readonly Role[]): "/suppliers" | "/audits" | "/my/assets" | null {
  if (roles.includes("officer")) return "/suppliers";
  if (roles.includes("auditor")) return "/audits";
  return roles.includes("supplier") ? "/my/assets" : null;
}

export function rolesFromToken(claims: unknown): Role[] {
  const names = (claims as { realm_access?: { roles?: unknown } })?.realm_access?.roles;
  if (!Array.isArray(names)) return [];
  return ROLES.filter((r) => names.includes(r));
}

export function decodeJwtPayload(token: string): Record<string, unknown> {
  const part = token.split(".")[1];
  if (!part) throw new Error("Access token is not a JWT");
  const b64 = part.replace(/-/g, "+").replace(/_/g, "/");
  const json = new TextDecoder().decode(Uint8Array.from(atob(b64), (c) => c.charCodeAt(0)));
  return JSON.parse(json) as Record<string, unknown>;
}
