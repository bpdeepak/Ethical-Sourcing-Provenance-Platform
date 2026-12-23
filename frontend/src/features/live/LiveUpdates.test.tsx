import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { StrictMode, type ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { Gate } from "@/auth/AuthProvider";
import { makeAuth } from "@/test/fakeAuth";
import { installFakeLocks } from "@/test/fakeLocks";
import { installFakeStreams, settle } from "@/test/fakeStreams";
import { LiveUpdates } from "./LiveUpdates";
import { useLiveEvent } from "./useLiveEvent";
import type { LiveEvent } from "./readStream";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

const keys = [
  ["notifications", { page: 0 }],
  ["unread"],
  ["alerts", { page: 0 }],
  ["alert", "x-1"],
  ["audits", { page: 0 }],
  ["audit", "x-1"],
  ["audit", "x-2"],
  ["me"],
  ["supplier", "SUP-002"],
  ["suppliers", { page: 0 }],
];

let locks: ReturnType<typeof installFakeLocks>;
let streams: ReturnType<typeof installFakeStreams>;
let client: QueryClient;

beforeEach(() => {
  locks = installFakeLocks();
  streams = installFakeStreams();
  current.auth = makeAuth({ roles: ["officer"] });
  client = new QueryClient();
  keys.forEach((key) => client.setQueryData(key, "cached"));
});

afterEach(() => {
  locks.restore();
  vi.unstubAllGlobals();
});

const app = (children: ReactNode = <LiveUpdates />) => (
  <StrictMode>
    <QueryClientProvider client={client}>
      <Gate>{children}</Gate>
    </QueryClientProvider>
  </StrictMode>
);

const stale = () =>
  keys.filter((key) => client.getQueryState(key)?.isInvalidated).map((key) => key.join(":"));

const inbox = ["notifications:[object Object]", "unread"];

async function receive(event: string, data: unknown) {
  await settle();
  streams.open()[0]!.send(event, data);
  await settle();
}

const notification = (kind: string, subjectType: string) => ({
  id: "n-1",
  kind,
  subjectType,
  subjectId: "x-1",
});

describe("LiveUpdates", () => {
  // A sync follows a reconnect, so events for any open list may have been missed.
  it("syncRefreshesEverythingAnEventCanTouch", async () => {
    render(app());
    await receive("sync", { unread: 4 });
    expect(stale()).toEqual(keys.map((key) => key.join(":")));
    expect(client.getQueryData(["unread"])).toBe("cached");
  });

  it.each([
    [
      "ALERT_RAISED",
      "ALERT",
      ["alerts:[object Object]", "supplier:SUP-002", "suppliers:[object Object]"],
    ],
    ["AUDIT_ASSIGNED", "AUDIT", ["audits:[object Object]", "audit:x-1"]],
    ["AUDIT_SCHEDULED", "AUDIT", ["audits:[object Object]", "audit:x-1"]],
    ["AUDIT_CLOSED", "AUDIT", ["audits:[object Object]", "audit:x-1"]],
    ["SUPPLIER_BANNED", "SUPPLIER", ["supplier:SUP-002"]],
    ["CERTIFICATE_EXPIRING", "CERTIFICATE", []],
  ])("%s refreshes what it touches", async (kind, subjectType, extra) => {
    render(app());
    await receive("notification", notification(kind, subjectType));
    expect(stale()).toEqual([...inbox, ...extra]);
  });

  it("readInAnotherTabRefreshesTheInbox", async () => {
    render(app());
    await settle();
    const otherTab = new BroadcastChannel("esp-stream:u-1");
    otherTab.postMessage({ type: "read" });
    await settle();
    otherTab.close();
    expect(stale()).toEqual(inbox);
  });

  it("useLiveEventReceivesEventsUntilUnmounted", async () => {
    const events: LiveEvent[] = [];
    function Listener() {
      useLiveEvent((e) => events.push(e));
      return null;
    }
    const view = render(
      app(
        <>
          <LiveUpdates />
          <Listener />
        </>,
      ),
    );
    await receive("sync", { unread: 1 });
    expect(events).toEqual([{ type: "sync", unread: 1 }]);
    view.rerender(app());
    await receive("sync", { unread: 2 });
    expect(events).toHaveLength(1);
  });

  it("strictModeRemountLeavesOneStream", async () => {
    const channels = new Set<BroadcastChannel>();
    class CountedChannel extends BroadcastChannel {
      constructor(name: string) {
        super(name);
        channels.add(this);
      }
      close() {
        channels.delete(this);
        super.close();
      }
    }
    vi.stubGlobal("BroadcastChannel", CountedChannel);
    const view = render(app());
    await settle();
    expect(streams.open()).toHaveLength(1);
    expect(locks.held.size).toBe(1);
    expect(locks.waiting).toHaveLength(0);
    expect(channels.size).toBe(1);
    view.unmount();
    await settle();
    expect(channels.size).toBe(0);
    expect(streams.open()).toHaveLength(0);
    expect(locks.held.size).toBe(0);
  });

  it("renewingTheTokenKeepsTheStream", async () => {
    const view = render(app());
    await settle();
    const auth = makeAuth({ roles: ["officer", "auditor"] });
    current.auth = auth;
    view.rerender(app());
    await settle();
    expect(streams.connections).toHaveLength(1);
    streams.open()[0]!.end();
    await vi.waitFor(() => expect(streams.connections).toHaveLength(2), 3000);
    expect(streams.connections[1]!.authorization).toBe(`Bearer ${auth.user.access_token}`);
  });

  it("signingOutStopsTheStream", async () => {
    const view = render(app());
    await settle();
    expect(streams.open()).toHaveLength(1);
    current.auth = { ...makeAuth({ roles: [] }), isAuthenticated: false, user: null };
    view.rerender(app());
    await settle();
    expect(streams.open()).toHaveLength(0);
    expect(locks.held.size).toBe(0);
  });
});
