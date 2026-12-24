import { renderHook } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { makeAuth } from "@/test/fakeAuth";
import { useSession } from "./useSession";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

describe("useSession", () => {
  it("rolesComeFromRealmAccess", () => {
    current.auth = makeAuth({ roles: ["supplier", "auditor"], supplierId: "SUP-001" });
    const { result } = renderHook(() => useSession());
    expect(result.current.user).toEqual({
      id: "u-1",
      name: "Asha Rao",
      roles: ["supplier", "auditor"],
      supplierId: "SUP-001",
    });
  });

  it("idIsTheTokenSubject", () => {
    current.auth = makeAuth({ roles: ["auditor"], id: "aud-7" });
    const { result } = renderHook(() => useSession());
    expect(result.current.user.id).toBe("aud-7");
  });
});
