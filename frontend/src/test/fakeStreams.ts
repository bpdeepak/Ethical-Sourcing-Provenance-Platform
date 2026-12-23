import { vi } from "vitest";

export type FakeConnection = {
  url: string;
  authorization: string | null;
  signal: AbortSignal;
  send: (event: string, data: unknown) => void;
  end: () => void;
};

/** Stands in for fetch: queued answers are used first, after that each call opens a stream. */
export function installFakeStreams() {
  const connections: FakeConnection[] = [];
  const answers: Array<() => Response> = [];

  vi.stubGlobal("fetch", async (url: string, init: RequestInit) => {
    const signal = init.signal!;
    signal.throwIfAborted();
    let stream!: ReadableStreamDefaultController<Uint8Array>;
    const body = new ReadableStream<Uint8Array>({ start: (c) => void (stream = c) });
    signal.addEventListener("abort", () => {
      try {
        stream.error(signal.reason);
      } catch {
        // The stream had already ended.
      }
    });
    connections.push({
      url,
      authorization: new Headers(init.headers).get("authorization"),
      signal,
      send: (event, data) =>
        stream.enqueue(
          new TextEncoder().encode(`event:${event}\ndata:${JSON.stringify(data)}\n\n`),
        ),
      end: () => stream.close(),
    });
    return answers.shift()?.() ?? new Response(body, { status: 200 });
  });

  return {
    connections,
    answers,
    open: () => connections.filter((c) => !c.signal.aborted),
  };
}

/** Lets promises, stream reads and channel messages finish without touching faked timers. */
export async function settle() {
  for (let i = 0; i < 10; i++) await new Promise((resolve) => setImmediate(resolve));
}
