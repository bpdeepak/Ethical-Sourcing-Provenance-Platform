import { render } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { makeAuth } from "@/test/fakeAuth";
import { Gate } from "./AuthProvider";
import { onSigninCallback } from "./oidcSettings";
import { useSession } from "./useSession";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({
  useAuth: () => current.auth,
  AuthProvider: ({ children }: { children: unknown }) => children,
}));

function Caller() {
  useSession();
  return null;
}

beforeEach(() => window.history.replaceState({}, "", "/"));

describe("Gate", () => {
  it("renewFailureRedirectsBackToRoute", () => {
    const auth = makeAuth({ roles: ["supplier"], supplierId: "SUP-001" });
    current.auth = auth;
    window.history.replaceState({}, "", "/my/assets?status=HELD#top");
    render(
      <Gate>
        <Caller />
        <Caller />
        <Caller />
      </Gate>,
    );

    auth.renewErrorHandlers.forEach((h) => h(new Error("refresh failed")));

    expect(auth.signinRedirect).toHaveBeenCalledTimes(1);
    expect(auth.signinRedirect).toHaveBeenCalledWith({
      state: { returnTo: "/my/assets?status=HELD#top" },
    });
  });
});

describe("onSigninCallback", () => {
  const user = (state: unknown) => ({ state }) as never;

  it("stripsCodeAndReturnsToSameOriginPath", () => {
    window.history.replaceState({}, "", "/?code=abc&state=xyz");
    onSigninCallback(user({ returnTo: "/my/assets?status=HELD" }));
    expect(window.location.pathname + window.location.search).toBe("/my/assets?status=HELD");
  });

  it.each(["https://evil.example/", "//evil.example/", 42, undefined])(
    "fallsBackToLandingForReturnTo %s",
    (returnTo) => {
      window.history.replaceState({}, "", "/?code=abc&state=xyz");
      onSigninCallback(user({ returnTo }));
      expect(window.location.pathname + window.location.search).toBe("/");
    },
  );
});
