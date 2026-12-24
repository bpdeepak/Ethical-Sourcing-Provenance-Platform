import "@testing-library/jest-dom/vitest";
import { cleanup, configure } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { setupServer } from "msw/node";
import { afterAll, afterEach, beforeAll } from "vitest";

// The first render in a file can take over a second on a busy machine.
configure({ asyncUtilTimeout: 5000 });

window.__ESP_CONFIG__ = {
  authority: "http://auth.test/realms/esp",
  clientId: "esp-spa",
  apiBase: "/api",
};

// The shell's bell asks for this on every screen; tests that care override it.
export const server = setupServer(
  http.get("*/api/notifications/unread-count", () => HttpResponse.json({ unread: 0 })),
);

beforeAll(() => server.listen({ onUnhandledRequest: "error" }));
afterEach(() => {
  cleanup();
  server.resetHandlers();
  localStorage.clear();
  delete document.documentElement.dataset.theme;
});
afterAll(() => server.close());

// jsdom does not implement scrolling; the router calls it after navigation.
window.scrollTo = () => {};

// jsdom has no Web Locks. Never granting one means no test opens the live stream unless it asks to.
Object.defineProperty(navigator, "locks", {
  configurable: true,
  value: { request: () => new Promise(() => {}) },
});
