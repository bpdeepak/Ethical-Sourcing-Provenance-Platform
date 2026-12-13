import { createRootRouteWithContext, Outlet } from "@tanstack/react-router";
import type { SessionUser } from "@/auth/roles";

export const Route = createRootRouteWithContext<{ user: SessionUser }>()({
  component: Outlet,
});
