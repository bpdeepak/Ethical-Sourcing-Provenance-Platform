import { describe, expect, it } from "vitest";
import { oidcSettings } from "./oidcSettings";

describe("oidcSettings", () => {
  it("keepsPkceStateInSessionStorageAndTokensOutOfWebStorage", async () => {
    const s = oidcSettings();
    window.sessionStorage.clear();
    window.localStorage.clear();
    await s.stateStore.set("k", "v");
    await s.userStore.set("u", "t");
    expect(window.sessionStorage.getItem("oidc.k")).toBe("v");
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.getItem("oidc.u")).toBeNull();
  });
});
