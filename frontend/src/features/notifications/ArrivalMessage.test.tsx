import { act, fireEvent, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { emitLiveEvent } from "@/features/live/useLiveEvent";
import { notification, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

let marked: string[];

beforeEach(async () => {
  stubMatchMedia();
  marked = [];
  server.use(
    http.get("*/api/notifications", () => HttpResponse.json(paged([]))),
    http.get("*/api/notifications/preferences", () =>
      HttpResponse.json({ emailEnabled: true, minSeverity: null }),
    ),
    http.post("*/api/notifications/:id/read", ({ params }) => {
      marked.push(String(params.id));
      return new HttpResponse(null, { status: 204 });
    }),
  );
  openAs(current, { roles: ["supplier"], supplierId: "SUP-002" }, "/notifications");
  await screen.findByText("No notifications yet.");
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

const arrive = (over: Parameters<typeof notification>[0] = {}) =>
  act(() =>
    emitLiveEvent({
      type: "notification",
      notification: notification({ title: "Audit scheduled", subjectType: "AUDIT", ...over }),
    }),
  );
const wait = (ms: number) => act(() => void vi.advanceTimersByTime(ms));
const message = () => screen.queryByRole("button", { name: "Dismiss" });

describe("ArrivalMessage", () => {
  it("appearsOnceInTheStatusRegionAndGoesAfter6Seconds", () => {
    const before = screen.getAllByRole("status");
    arrive();
    const region = message()!.closest<HTMLElement>('[role="status"]')!;
    expect(before).toContain(region);
    expect(screen.getAllByText("Audit scheduled")).toHaveLength(1);
    expect(region).toHaveTextContent("Audit scheduled");
    wait(5_999);
    expect(message()).toBeInTheDocument();
    wait(1);
    expect(message()).not.toBeInTheDocument();
    expect(region).toBeInTheDocument();
  });

  it("showsOnlyTheNewestWithAFresh6Seconds", () => {
    arrive();
    wait(4_000);
    arrive({ id: uuid(20), title: "Audit passed" });
    expect(screen.queryByText("Audit scheduled")).not.toBeInTheDocument();
    wait(4_000);
    expect(screen.getByText("Audit passed")).toBeInTheDocument();
  });

  it.each([
    ["hovered", fireEvent.mouseEnter, fireEvent.mouseLeave],
    ["focused", fireEvent.focus, fireEvent.blur],
  ])("waitsWhile %s", (_, start, stop) => {
    arrive();
    const dismiss = message()!;
    start(dismiss.parentElement!);
    wait(60_000);
    expect(message()).toBeInTheDocument();
    stop(dismiss.parentElement!);
    wait(6_000);
    expect(message()).not.toBeInTheDocument();
  });

  it("aNewerArrivalLeavesEvenIfTheOneItReplacedHadFocus", () => {
    arrive();
    act(() => screen.getByRole("link", { name: "Open" }).focus());
    arrive({ id: uuid(22), subjectType: "SOMETHING_NEW" });
    expect(message()).toBeInTheDocument();
    wait(6_000);
    expect(message()).not.toBeInTheDocument();
  });

  it("canBeDismissedAndTheNextOneStillTimesOut", () => {
    arrive();
    fireEvent.focus(message()!);
    fireEvent.click(message()!);
    expect(message()).not.toBeInTheDocument();
    arrive();
    wait(6_000);
    expect(message()).not.toBeInTheDocument();
  });

  it("staysAwayInAHiddenTab", () => {
    vi.spyOn(document, "visibilityState", "get").mockReturnValue("hidden");
    arrive();
    expect(message()).not.toBeInTheDocument();
  });

  it("ignoresEventsThatAreNotArrivals", () => {
    act(() => emitLiveEvent({ type: "sync", unread: 3 }));
    act(() => emitLiveEvent({ type: "read" }));
    expect(message()).not.toBeInTheDocument();
  });

  it("opensThePageAndMarksItRead", async () => {
    arrive({ id: uuid(21), subjectType: "CERTIFICATE" });
    const link = screen.getByRole("link", { name: "Open" });
    expect(link).toHaveAttribute("href", "/my/certificates");
    server.use(http.get("*/api/suppliers/me", () => HttpResponse.json({}, { status: 404 })));
    vi.useRealTimers();
    fireEvent.click(link);
    await waitFor(() => expect(marked).toEqual([uuid(21)]));
    expect(message()).not.toBeInTheDocument();
  });

  it("hasNoOpenLinkWithoutAPage", () => {
    arrive({ subjectType: "SOMETHING_NEW" });
    expect(screen.queryByRole("link", { name: "Open" })).not.toBeInTheDocument();
  });
});
