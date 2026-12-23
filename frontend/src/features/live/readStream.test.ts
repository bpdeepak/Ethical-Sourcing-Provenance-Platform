import { createServer, type IncomingMessage, type ServerResponse } from "node:http";
import type { AddressInfo } from "node:net";
import { http, passthrough } from "msw";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiProblem } from "@/api/problem";
import { server } from "@/test/setup";
import { readStream, type LiveEvent } from "./readStream";

const encoder = new TextEncoder();

// A real server: MSW does not pass an abort on to a mocked body, so it cannot show a freed connection.
let api: ReturnType<typeof createServer>;
let url: string;
let answer: (request: IncomingMessage, response: ServerResponse) => void;

beforeEach(async () => {
  api = createServer((request, response) => answer(request, response));
  await new Promise<void>((resolve) => api.listen(0, "127.0.0.1", resolve));
  url = `http://127.0.0.1:${(api.address() as AddressInfo).port}/api/notifications/stream`;
  server.use(http.get(url, () => passthrough()));
});

afterEach(async () => {
  vi.restoreAllMocks();
  api.closeAllConnections();
  await new Promise((resolve) => api.close(resolve));
});

/** Serves one open stream and gives the test its server side. */
function serveStream(status = 200, headers: Record<string, string> = {}) {
  const requests: IncomingMessage[] = [];
  const cancelled = vi.fn();
  let response!: ServerResponse;
  answer = (request, res) => {
    requests.push(request);
    response = res;
    res.on("close", () => {
      if (!res.writableEnded) cancelled();
    });
    res.writeHead(status, { "Content-Type": "text/event-stream", ...headers });
    res.flushHeaders();
  };
  return {
    requests,
    cancelled,
    write: (data: string | Uint8Array) => void response.write(data),
    end: () => void response.end(),
    connected: () => vi.waitFor(() => expect(requests).toHaveLength(1)),
  };
}

function read(over: Partial<Parameters<typeof readStream>[0]> = {}) {
  const events: LiveEvent[] = [];
  const done = readStream({
    url,
    token: "secret-token",
    signal: new AbortController().signal,
    idleMs: 5000,
    onEvent: (e) => events.push(e),
    ...over,
  });
  done.catch(() => {}); // Asserted later; this only avoids an unhandled rejection meanwhile.
  return { events, done };
}

const pause = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

describe("readStream", () => {
  it("joinsAnEventSplitAcrossChunks", async () => {
    const stream = serveStream();
    const { events, done } = read();
    await stream.connected();
    stream.write("event:sy");
    await pause(10);
    stream.write('nc\ndata:{"unre');
    await pause(10);
    stream.write('ad":3}\n');
    await pause(10);
    expect(events).toEqual([]);
    stream.write("\n");
    stream.end();
    await done;
    expect(events).toEqual([{ type: "sync", unread: 3 }]);
  });

  it("passesOnANotificationSplitInsideACharacter", async () => {
    const stream = serveStream();
    const { events, done } = read();
    await stream.connected();
    const notification = { id: "n-1", kind: "ALERT_RAISED", title: "Größe" };
    const text = `event:notification\ndata:${JSON.stringify(notification)}\n\n`;
    const bytes = encoder.encode(text);
    const middle = encoder.encode(text.slice(0, text.indexOf("ö"))).length + 1;
    stream.write(bytes.slice(0, middle));
    await pause(10);
    stream.write(bytes.slice(middle));
    stream.end();
    await done;
    expect(events).toEqual([{ type: "notification", notification }]);
  });

  it("ignoresComments", async () => {
    const stream = serveStream();
    const { events, done } = read();
    await stream.connected();
    stream.write(":keep-alive\n\n");
    stream.end();
    await done;
    expect(events).toEqual([]);
  });

  it("skipsUnknownAndMalformedEvents", async () => {
    const stream = serveStream();
    const { events, done } = read();
    await stream.connected();
    stream.write('event:later\ndata:{"a":1}\n\n');
    stream.write("event:sync\ndata:{oops\n\n");
    stream.write("event:sync\ndata:null\n\n");
    stream.write("event:notification\ndata:{}\n\n");
    stream.write('event:sync\ndata:{"unread":1}\n\n');
    stream.end();
    await done;
    expect(events).toEqual([{ type: "sync", unread: 1 }]);
  });

  it("abortsASilentStream", async () => {
    const stream = serveStream();
    const { done } = read({ idleMs: 50 });
    await expect(done).rejects.toThrow("silent");
    await vi.waitFor(() => expect(stream.cancelled).toHaveBeenCalled());
  });

  it("staysOpenWhileHeartbeatsArrive", async () => {
    const stream = serveStream();
    const { events, done } = read({ idleMs: 200 });
    await stream.connected();
    for (let i = 0; i < 6; i++) {
      await pause(60);
      stream.write(":keep-alive\n\n");
    }
    stream.write('event:sync\ndata:{"unread":2}\n\n');
    stream.end();
    await done;
    expect(events).toEqual([{ type: "sync", unread: 2 }]);
  });

  it("releasesTheBodyWhenStopped", async () => {
    const stream = serveStream();
    const stop = new AbortController();
    const { events, done } = read({ signal: stop.signal });
    await stream.connected();
    stream.write('event:sync\ndata:{"unread":2}\n\n');
    await vi.waitFor(() => expect(events).toHaveLength(1));
    stop.abort();
    await expect(done).rejects.toThrow();
    await vi.waitFor(() => expect(stream.cancelled).toHaveBeenCalled());
  });

  it("sendsTheTokenAsAHeaderOnly", async () => {
    const stream = serveStream();
    const fetchSpy = vi.spyOn(globalThis, "fetch");
    const { done } = read();
    await stream.connected();
    stream.end();
    await done;
    expect(stream.requests[0]!.headers.authorization).toBe("Bearer secret-token");
    expect(stream.requests[0]!.url).toBe("/api/notifications/stream");
    expect(fetchSpy.mock.calls[0]![1]).toMatchObject({ cache: "no-store" });
  });

  it("rejectsWithTheProblemAndReleasesItsBody", async () => {
    const stream = serveStream(429, { "Retry-After": "30" });
    const error = await read().done.catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiProblem);
    expect(error).toMatchObject({ status: 429, retryAfterSeconds: 30 });
    await vi.waitFor(() => expect(stream.cancelled).toHaveBeenCalled());
  });
});
