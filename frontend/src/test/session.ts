import { vi } from "vitest";
import { makeAuth, type FakeAuthOptions } from "./fakeAuth";
import { renderApp } from "./renderApp";

/** Holder for the fake auth that a test file's hoisted react-oidc-context mock reads. */
export type AuthHolder = { auth: unknown };

export function stubMatchMedia() {
  vi.stubGlobal("matchMedia", () => ({
    matches: false,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
}

export function openAs(holder: AuthHolder, opts: FakeAuthOptions, path: string) {
  holder.auth = makeAuth(opts);
  return renderApp(path);
}
