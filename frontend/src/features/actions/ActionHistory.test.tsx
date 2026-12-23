import { screen } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { action, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { makeAuth, type FakeAuthOptions } from "@/test/fakeAuth";
import { renderWithClient } from "@/test/renderWithClient";
import { type AuthHolder } from "@/test/session";
import { server } from "@/test/setup";
import { ActionHistory } from "./ActionHistory";
import { actionLabel } from "./actionLabel";

const current = vi.hoisted((): AuthHolder => ({ auth: {} }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));
beforeEach(() => {
  current.auth = makeAuth({ roles: ["officer"] });
});

const open = (roles?: FakeAuthOptions) => {
  if (roles) current.auth = makeAuth(roles);
  return renderWithClient(<ActionHistory subjectType="ALERT" subjectId={uuid(1)} />);
};

describe("ActionHistory", () => {
  afterEach(() => vi.useRealTimers());

  it("showsNamesShortIdsAndSystem", async () => {
    let url: URL | undefined;
    server.use(
      http.get("*/api/actions", ({ request }) => {
        url = new URL(request.url);
        return HttpResponse.json(
          paged([
            action({ eventId: uuid(1), action: "alert.resolve" }),
            action({
              eventId: uuid(2),
              action: "alert.acknowledge",
              actorId: "abcdef12-3456",
              actorName: null,
            }),
            action({ eventId: uuid(3), action: "new.thing", actorId: "system", actorName: null }),
          ]),
        );
      }),
    );
    open();
    const rows = await screen.findAllByRole("listitem");
    expect(rows[0]).toHaveTextContent("Resolved");
    expect(rows[0]).toHaveTextContent("Asha Rao");
    expect(rows[1]).toHaveTextContent("Acknowledged");
    expect(rows[1]).toHaveTextContent("abcdef12");
    expect(rows[1]).not.toHaveTextContent("abcdef12-3456");
    expect(rows[2]).toHaveTextContent("new.thing");
    expect(rows[2]).toHaveTextContent("System");
    expect(url?.searchParams.get("subjectType")).toBe("ALERT");
    expect(url?.searchParams.get("subjectId")).toBe(uuid(1));
  });

  it("refetchesEveryFiveSecondsWhileShown", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    let calls = 0;
    server.use(
      http.get("*/api/actions", () => {
        calls += 1;
        return HttpResponse.json(paged(calls > 1 ? [action({ action: "alert.resolve" })] : []));
      }),
    );
    open();
    await screen.findByText("Nothing recorded yet.");
    await vi.advanceTimersByTimeAsync(5000);
    expect(await screen.findByText("Resolved")).toBeInTheDocument();
  });

  it("isForOfficersOnly", () => {
    open({ roles: ["auditor"] });
    expect(screen.queryByRole("heading", { name: "History" })).not.toBeInTheDocument();
  });

  it("labelsEveryRecordedAction", () => {
    const codes = [
      ...["register", "approve", "reject", "ban", "reinstate", "update-profile"],
      ...["add-site", "update-site", "remove-site"],
    ]
      .map((c) => `supplier.${c}`)
      .concat(
        ["certificate.submit", "certificate.verify", "certificate.reject"],
        ["rule.create", "rule.update", "alert.acknowledge", "alert.resolve", "alert.dismiss"],
        ["schedule", "start", "add-finding", "remove-finding", "close", "cancel"].map(
          (c) => `audit.${c}`,
        ),
      );
    expect(codes.filter((c) => actionLabel(c) === c)).toEqual([]);
  });
});
