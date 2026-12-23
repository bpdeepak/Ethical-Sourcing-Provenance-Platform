import { fireEvent, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { notification, paged } from "@/test/complianceFixtures";
import { uuid } from "@/test/fixtures";
import { openAs, stubMatchMedia } from "@/test/session";
import { server } from "@/test/setup";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

const supplier = { roles: ["supplier"], supplierId: "SUP-002" };

const certificate = notification({
  id: uuid(11),
  kind: "CERTIFICATE_EXPIRING",
  severity: null,
  title: "GOTS certificate expiring",
  body: "Your GOTS certificate expires soon.",
  subjectType: "CERTIFICATE",
  createdAt: "2026-12-22T02:00:00.000001Z",
});
// A supplier has no page for an alert, so these two rows are plain buttons.
const scheduled = notification({
  id: uuid(12),
  kind: "AUDIT_SCHEDULED",
  severity: null,
  title: "Audit scheduled",
  subjectType: "ALERT",
  createdAt: "2026-12-23T09:41:00.5Z",
});
const passed = notification({
  id: uuid(13),
  kind: "AUDIT_CLOSED",
  severity: null,
  title: "Audit passed",
  subjectType: "ALERT",
  read: true,
  createdAt: "2026-12-09T16:12:00Z",
});

let listed: URLSearchParams[];
let marked: string[];
let readBefore: unknown[];

function inbox(rows = [certificate, scheduled, passed], total = rows.length) {
  server.use(
    http.get("*/api/notifications", ({ request }) => {
      listed.push(new URL(request.url).searchParams);
      return HttpResponse.json(paged(rows, total));
    }),
  );
}

beforeEach(() => {
  stubMatchMedia();
  listed = [];
  marked = [];
  readBefore = [];
  inbox();
  server.use(
    http.get("*/api/notifications/unread-count", () => HttpResponse.json({ unread: 2 })),
    http.get("*/api/notifications/preferences", () =>
      HttpResponse.json({ emailEnabled: true, minSeverity: null }),
    ),
    http.post("*/api/notifications/:id/read", ({ params }) => {
      marked.push(String(params.id));
      return new HttpResponse(null, { status: 204 });
    }),
    http.post("*/api/notifications/read-all", async ({ request }) => {
      readBefore.push(await request.json());
      return new HttpResponse(null, { status: 204 });
    }),
    http.get("*/api/suppliers/me", () =>
      HttpResponse.json({ status: 404, title: "Supplier not found" }, { status: 404 }),
    ),
  );
});

const open = (path = "/notifications") => openAs(current, supplier, path);
const row = (name: RegExp) => screen.findByRole("button", { name });
const markAll = () => screen.queryByRole("button", { name: "Mark all as read" });

describe("NotificationsPage", () => {
  it("listsNewestAndSaysWhichAreUnread", async () => {
    open();
    expect(await row(/Audit scheduled/)).toHaveTextContent("Unread");
    expect(await row(/Audit passed/)).not.toHaveTextContent("Unread");
    expect(screen.getByRole("link", { name: /GOTS certificate expiring/ })).toHaveTextContent(
      "Unread",
    );
    expect(await screen.findByRole("button", { name: "Unread 2" })).toBeInTheDocument();
    expect(listed[0]!.get("unread")).toBeNull();
    expect(listed[0]!.get("page")).toBe("0");
  });

  it("openingARowMarksItReadAndNavigates", async () => {
    open();
    fireEvent.click(await screen.findByRole("link", { name: /GOTS certificate expiring/ }));
    await waitFor(() => expect(marked).toEqual([uuid(11)]));
    expect(await screen.findByText("Supplier not found")).toBeInTheDocument();
    expect(screen.getByRole("navigation", { name: "Breadcrumb" })).toHaveTextContent(
      "My certificates",
    );
  });

  it("missingSubjectStillMarksRead", async () => {
    inbox([notification({ id: uuid(14), subjectType: "SUPPLIER", title: "Supplier banned" })]);
    open();
    fireEvent.click(await screen.findByRole("link", { name: /Supplier banned/ }));
    await waitFor(() => expect(marked).toEqual([uuid(14)]));
    expect(await screen.findByText("Supplier not found")).toBeInTheDocument();
  });

  it("aFailedMarkReadDoesNotStopNavigation", async () => {
    server.use(http.post("*/api/notifications/:id/read", () => HttpResponse.error()));
    open();
    fireEvent.click(await screen.findByRole("link", { name: /GOTS certificate expiring/ }));
    expect(await screen.findByText("Supplier not found")).toBeInTheDocument();
  });

  it("aRowWithNoPageOnlyMarksItRead", async () => {
    open();
    fireEvent.click(await row(/Audit passed/));
    fireEvent.click(await row(/Audit scheduled/));
    await waitFor(() => expect(marked).toEqual([uuid(12)]));
    await waitFor(() => expect(listed.length).toBeGreaterThan(1));
  });

  it("aFailedMarkReadIsShownWhenTheReaderStays", async () => {
    server.use(
      http.post("*/api/notifications/:id/read", () =>
        HttpResponse.json({ status: 500, title: "Could not mark it" }, { status: 500 }),
      ),
    );
    open();
    fireEvent.click(await row(/Audit scheduled/));
    expect(await screen.findByText("Could not mark it")).toBeInTheDocument();
  });

  it("markAllSendsTheNewestCreatedAtOnThePage", async () => {
    open();
    await row(/Audit scheduled/);
    fireEvent.click(markAll()!);
    await waitFor(() => expect(readBefore).toEqual([{ before: scheduled.createdAt }]));
    await waitFor(() => expect(listed.length).toBeGreaterThan(1));
  });

  it("markAllIsOnlyOnTheFirstPage", async () => {
    inbox([scheduled], 21);
    open("/notifications?page=1");
    await row(/Audit scheduled/);
    expect(listed[0]!.get("page")).toBe("1");
    expect(markAll()).not.toBeInTheDocument();
  });

  it("theUnreadFilterLivesInTheUrl", async () => {
    open("/notifications?page=1");
    await row(/Audit scheduled/);
    fireEvent.click(await screen.findByRole("button", { name: "Unread 2" }));
    await waitFor(() => expect(listed.at(-1)!.get("unread")).toBe("true"));
    expect(listed.at(-1)!.get("page")).toBe("0");
    expect(screen.getByRole("button", { name: "Unread 2" })).toHaveAttribute(
      "aria-pressed",
      "true",
    );
  });

  it("saysWhenThereIsNothing", async () => {
    inbox([]);
    open("/notifications?unread=true");
    expect(await screen.findByText("Nothing unread.")).toBeInTheDocument();
    expect(markAll()).not.toBeInTheDocument();
  });

  it.each([
    ["one", () => row(/Audit scheduled/)],
    ["all", () => screen.findByRole("button", { name: "Mark all as read" })],
  ])("marking %s as read tells the other tabs", async (_, button) => {
    const heard: unknown[] = [];
    const otherTab = new BroadcastChannel("esp-stream:u-1");
    otherTab.onmessage = (message) => heard.push(message.data);
    try {
      open();
      fireEvent.click(await button());
      await waitFor(() => expect(heard).toEqual([{ type: "read" }]));
    } finally {
      otherTab.close();
    }
  });
});
