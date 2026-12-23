import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { setupServer } from "msw/node";
import { afterAll, afterEach, beforeAll } from "vitest";

window.__ESP_CONFIG__ = {
  authority: "http://auth.test/realms/esp",
  clientId: "esp-spa",
  apiBase: "/api",
};

export const server = setupServer();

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
