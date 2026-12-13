import { redirect } from "@tanstack/react-router";
import { landingFor, type Role, type SessionUser } from "./roles";

export class ForbiddenError extends Error {
  constructor() {
    super("Your role cannot open this page");
    this.name = "ForbiddenError";
  }
}

/** Route guard: a signed-in user without one of the roles gets the 403 page, never a redirect loop. */
export function requireRole(...allowed: Role[]) {
  return ({ context }: { context: { user: SessionUser } }) => {
    if (!context.user.roles.some((r) => allowed.includes(r))) throw new ForbiddenError();
  };
}

export function redirectToLanding({ context }: { context: { user: SessionUser } }): never {
  const to = landingFor(context.user.roles);
  if (!to) throw new ForbiddenError();
  throw redirect({ to });
}
