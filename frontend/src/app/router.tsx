import {
  createRouter,
  RouterProvider,
  type ErrorComponentProps,
  type RouterHistory,
} from "@tanstack/react-router";
import { useState } from "react";
import { ForbiddenError } from "@/auth/guards";
import type { SessionUser } from "@/auth/roles";
import { useSession } from "@/auth/useSession";
import { routeTree } from "@/routeTree.gen";
import { Forbidden } from "./Forbidden";

function RouteError({ error }: ErrorComponentProps) {
  if (error instanceof ForbiddenError) return <Forbidden />;
  return (
    <section className="max-w-md space-y-3">
      <h1 className="text-xl font-medium">Something went wrong</h1>
      <p className="text-text-2">{error instanceof Error ? error.message : String(error)}</p>
    </section>
  );
}

function createAppRouter(history?: RouterHistory) {
  return createRouter({
    routeTree,
    history,
    // The real user arrives through RouterProvider's context prop.
    context: { user: undefined as unknown as SessionUser },
    defaultErrorComponent: RouteError,
    defaultNotFoundComponent: () => <h1 className="text-xl font-medium">Page not found</h1>,
  });
}

declare module "@tanstack/react-router" {
  interface Register {
    router: ReturnType<typeof createAppRouter>;
  }
}

export function AppRouter({ history }: { history?: RouterHistory }) {
  const { user } = useSession();
  const [router] = useState(() => createAppRouter(history));
  return <RouterProvider router={router} context={{ user }} />;
}
