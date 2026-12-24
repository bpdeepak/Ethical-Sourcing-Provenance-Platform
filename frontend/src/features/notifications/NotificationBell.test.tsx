import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  createMemoryHistory,
  createRootRoute,
  createRouter,
  RouterProvider,
} from "@tanstack/react-router";
import { render, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { NotificationBell } from "./NotificationBell";

function show() {
  const router = createRouter({
    routeTree: createRootRoute({ component: NotificationBell }),
    history: createMemoryHistory(),
  });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <RouterProvider router={router as never} />
    </QueryClientProvider>,
  );
  return client;
}

const count = (unread: number) =>
  server.use(http.get("*/api/notifications/unread-count", () => HttpResponse.json({ unread })));

describe("NotificationBell", () => {
  it.each([
    [0, "Notifications", ""],
    [2, "Notifications, 2 unread", "2"],
    [99, "Notifications, 99 unread", "99"],
    [100, "Notifications, 100 unread", "99+"],
  ])("with %i unread", async (unread, name, badge) => {
    count(unread);
    show();
    const link = await screen.findByRole("link", { name });
    await waitFor(() => expect(link.textContent).toBe(badge));
    expect(link).toHaveAttribute("href", "/notifications");
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("keepsItsLastCountWhenTheRequestFails", async () => {
    count(3);
    const client = show();
    await screen.findByRole("link", { name: "Notifications, 3 unread" });
    server.use(http.get("*/api/notifications/unread-count", () => HttpResponse.error()));
    await client.invalidateQueries({ queryKey: ["unread"] });
    expect(client.getQueryState(["unread"])?.status).toBe("error");
    expect(screen.getByRole("link", { name: "Notifications, 3 unread" })).toBeInTheDocument();
  });
});
