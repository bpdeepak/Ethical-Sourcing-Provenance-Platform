import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { installFakeLocks } from "@/test/fakeLocks";
import { installFakeStreams, settle } from "@/test/fakeStreams";
import { announceRead, startLiveStream } from "./liveStream";
import type { LiveEvent } from "./readStream";

let locks: ReturnType<typeof installFakeLocks>;
let streams: ReturnType<typeof installFakeStreams>;
let stops: Array<() => void>;
let currentToken: string;

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["setTimeout", "clearTimeout"] });
  vi.spyOn(Math, "random").mockReturnValue(1); // The longest jitter is the plain delay.
  locks = installFakeLocks();
  streams = installFakeStreams();
  stops = [];
  currentToken = "t-1";
});

afterEach(async () => {
  stops.forEach((stop) => stop());
  await settle();
  expect(locks.held.size).toBe(0);
  expect(locks.waiting).toHaveLength(0);
  expect(vi.getTimerCount()).toBe(0);
  locks.restore();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

async function openTab(onEvent?: (e: LiveEvent) => void, userId = "u-1") {
  const events: LiveEvent[] = [];
  const stop = startLiveStream({
    userId,
    token: () => currentToken,
    onEvent: onEvent ?? ((e) => events.push(e)),
  });
  stops.push(stop);
  await settle();
  return { events, stop };
}

const last = () => streams.connections.at(-1)!;

/** The next connection opens after `ms`, and not a millisecond sooner. */
async function expectReconnectAfter(ms: number) {
  await settle();
  const before = streams.connections.length;
  vi.advanceTimersByTime(ms - 1);
  await settle();
  expect(streams.connections).toHaveLength(before);
  vi.advanceTimersByTime(1);
  await settle();
  expect(streams.connections).toHaveLength(before + 1);
}

const failWith = (status: number, headers?: HeadersInit) =>
  streams.answers.push(() => new Response(null, { status, headers }));

describe("startLiveStream", () => {
  it("sharesOneStreamBetweenTabs", async () => {
    const a = await openTab();
    const b = await openTab();
    last().send("sync", { unread: 2 });
    await settle();
    expect(streams.connections).toHaveLength(1);
    expect(a.events).toEqual([{ type: "sync", unread: 2 }]);
    expect(b.events).toEqual([{ type: "sync", unread: 2 }]);
  });

  it("keepsDifferentUsersApart", async () => {
    const a = await openTab(undefined, "u-1");
    const b = await openTab(undefined, "u-2");
    expect(streams.connections).toHaveLength(2);
    streams.connections[0]!.send("sync", { unread: 2 });
    await settle();
    expect(a.events).toEqual([{ type: "sync", unread: 2 }]);
    expect(b.events).toEqual([]);
  });

  it("nextTabTakesOver", async () => {
    const a = await openTab();
    const b = await openTab();
    a.stop();
    await settle();
    expect(streams.connections).toHaveLength(2);
    expect(streams.open()).toHaveLength(1);
    last().send("sync", { unread: 1 });
    await settle();
    expect(b.events).toEqual([{ type: "sync", unread: 1 }]);
    expect(a.events).toEqual([]);
  });

  it("waitsForRetryAfterOn429", async () => {
    failWith(429, { "Retry-After": "30" });
    await openTab();
    await expectReconnectAfter(30_000);
  });

  it("backsOffUpTo30Seconds", async () => {
    for (let i = 0; i < 7; i++) failWith(i % 2 ? 401 : 502);
    await openTab();
    for (const seconds of [1, 2, 4, 8, 16, 30, 30]) await expectReconnectAfter(seconds * 1000);
  });

  it("reconnectsAfterANormalEndWithTheCurrentToken", async () => {
    await openTab();
    expect(last().authorization).toBe("Bearer t-1");
    last().send("sync", { unread: 0 });
    await settle();
    last().end();
    await settle();
    currentToken = "t-2";
    await expectReconnectAfter(1000);
    expect(last().authorization).toBe("Bearer t-2");
  });

  it("resetsTheBackOffOnceAnEventArrives", async () => {
    failWith(502);
    failWith(502);
    await openTab();
    await expectReconnectAfter(1000);
    await expectReconnectAfter(2000);
    last().send("sync", { unread: 0 });
    await settle();
    last().end();
    await expectReconnectAfter(1000);
  });

  it("keepsBackingOffWhenConnectionsEndWithoutAnEvent", async () => {
    await openTab();
    last().end();
    await expectReconnectAfter(1000);
    last().end();
    await expectReconnectAfter(2000);
  });

  it("reconnectsWhenSilentFor45Seconds", async () => {
    await openTab();
    vi.advanceTimersByTime(44_999);
    await settle();
    expect(last().signal.aborted).toBe(false);
    vi.advanceTimersByTime(1);
    await settle();
    expect(last().signal.aborted).toBe(true);
    await expectReconnectAfter(1000);
  });

  it("stopsForGoodOn403", async () => {
    failWith(403);
    await openTab();
    vi.advanceTimersByTime(600_000);
    await settle();
    expect(streams.connections).toHaveLength(1);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("stoppingReleasesTheLockAndAbortsTheRequest", async () => {
    const tab = await openTab();
    expect(locks.held.size).toBe(1);
    tab.stop();
    await settle();
    expect(last().signal.aborted).toBe(true);
    expect(locks.held.size).toBe(0);
  });

  it("stoppingDuringABackOffReleasesTheLock", async () => {
    failWith(502);
    const tab = await openTab();
    tab.stop();
    await settle();
    expect(locks.held.size).toBe(0);
    expect(vi.getTimerCount()).toBe(0);
  });

  it("stoppingWhileWaitingForTheLockIsNotAnError", async () => {
    const logged = vi.spyOn(console, "error").mockImplementation(() => {});
    await openTab();
    const b = await openTab();
    expect(locks.waiting).toHaveLength(1);
    b.stop();
    await settle();
    expect(locks.waiting).toHaveLength(0);
    expect(streams.connections).toHaveLength(1);
    expect(logged).not.toHaveBeenCalled();
  });

  it("aThrowingHandlerDoesNotEndTheStream", async () => {
    const logged = vi.spyOn(console, "error").mockImplementation(() => {});
    const handler = vi.fn(() => {
      throw new Error("handler broke");
    });
    await openTab(handler);
    last().send("sync", { unread: 1 });
    last().send("sync", { unread: 2 });
    await settle();
    expect(handler).toHaveBeenCalledTimes(2);
    expect(logged).toHaveBeenCalledTimes(2);
    expect(streams.open()).toHaveLength(1);
  });

  it("announceReadReachesTheOtherTabs", async () => {
    const a = await openTab();
    const b = await openTab();
    announceRead();
    await settle();
    expect(a.events).toEqual([{ type: "read" }]);
    expect(b.events).toEqual([]);
  });

  it("neverPutsTheTokenInTheUrlOrTheChannel", async () => {
    const seen: unknown[] = [];
    const listener = new BroadcastChannel("esp-stream:u-1");
    listener.onmessage = (m) => seen.push(m.data);
    await openTab();
    last().send("sync", { unread: 1 });
    await settle();
    listener.close();
    expect(seen).toEqual([{ type: "sync", unread: 1 }]);
    expect(last().url).toMatch(/\/api\/notifications\/stream$/);
  });
});
