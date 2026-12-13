export type Role = "officer" | "supplier" | "auditor";

const ROLES: readonly Role[] = ["officer", "supplier", "auditor"];

export type SessionUser = { name: string; roles: Role[]; supplierId: string | null };

export function landingFor(roles: readonly Role[]): "/suppliers" | "/my/assets" {
  return roles.includes("officer") || roles.includes("auditor") ? "/suppliers" : "/my/assets";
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
