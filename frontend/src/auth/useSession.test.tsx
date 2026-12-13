import { renderHook } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { makeAuth } from "@/test/fakeAuth";
import { useSession } from "./useSession";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

beforeEach(() => {
  window.history.replaceState({}, "", "/");
});

describe("useSession", () => {
  it("rolesComeFromRealmAccess", () => {
    current.auth = makeAuth({ roles: ["supplier", "auditor"], supplierId: "SUP-001" });
    const { result } = renderHook(() => useSession());
    expect(result.current.user).toEqual({
      name: "Asha Rao",
      roles: ["supplier", "auditor"],
      supplierId: "SUP-001",
    });
  });

  it("renewFailureRedirectsBackToRoute", () => {
    const auth = makeAuth({ roles: ["supplier"], supplierId: "SUP-001" });
    current.auth = auth;
    window.history.replaceState({}, "", "/my/assets?status=HELD#top");
    renderHook(() => useSession());

    auth.renewErrorHandlers.forEach((h) => h(new Error("refresh failed")));

    expect(auth.signinRedirect).toHaveBeenCalledWith({
      state: { returnTo: "/my/assets?status=HELD#top" },
    });
  });
});
