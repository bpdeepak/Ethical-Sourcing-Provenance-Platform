import { afterEach, describe, expect, it } from "vitest";
import { loadConfig } from "./config";

afterEach(() => {
  delete window.__ESP_CONFIG__;
});

describe("loadConfig", () => {
  it("returnsTheConfigWhenComplete", () => {
    window.__ESP_CONFIG__ = { authority: "http://a", clientId: "c", apiBase: "/api" };
    expect(loadConfig()).toEqual({ authority: "http://a", clientId: "c", apiBase: "/api" });
  });

  it("missingAuthorityThrowsReadableError", () => {
    window.__ESP_CONFIG__ = { clientId: "c", apiBase: "/api" };
    expect(() => loadConfig()).toThrow(/missing "authority"/);
  });

  it("missingConfigObjectThrowsReadableError", () => {
    expect(() => loadConfig()).toThrow(/config\.js/);
  });
});
