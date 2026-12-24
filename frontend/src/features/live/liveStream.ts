import { apiOrigin } from "@/api/client";
import { ApiProblem } from "@/api/problem";
import { readStream, type LiveEvent } from "./readStream";

const IDLE_MS = 45_000; // Three missed heartbeats.
const FIRST_RETRY_MS = 1_000;
const MAX_RETRY_MS = 30_000;

type LiveStreamOptions = {
  userId: string;
  token: () => string | undefined;
  onEvent: (event: LiveEvent) => void;
};

let openChannel: BroadcastChannel | undefined;

/** Tells the user's other tabs that something was marked as read. */
export function announceRead() {
  openChannel?.postMessage({ type: "read" } satisfies LiveEvent);
}

/** Joins the stream this user's tabs share; the returned function leaves it. */
export function startLiveStream({ userId, token, onEvent }: LiveStreamOptions): () => void {
  const name = `esp-stream:${userId}`;
  const stopping = new AbortController();
  const { signal } = stopping;
  const channel = new BroadcastChannel(name);
  openChannel = channel;

  const handle = (event: LiveEvent) => {
    if (signal.aborted) return;
    try {
      onEvent(event);
    } catch (error) {
      console.error("A live event handler failed", error);
    }
  };
  channel.onmessage = (message: MessageEvent<LiveEvent>) => handle(message.data);

  const publish = (event: LiveEvent) => {
    if (signal.aborted) return;
    channel.postMessage(event);
    handle(event); // A channel does not deliver to its sender.
  };

  // The browser grants the lock to one tab, and to the next when that tab closes.
  navigator.locks
    .request(name, { signal }, () => keepReading(token, signal, publish))
    .catch((error: unknown) => {
      if (!signal.aborted) console.error("Live updates stopped", error);
    });

  return () => {
    stopping.abort();
    channel.close();
    if (openChannel === channel) openChannel = undefined;
  };
}

async function keepReading(
  token: () => string | undefined,
  signal: AbortSignal,
  publish: (event: LiveEvent) => void,
) {
  const url = `${apiOrigin()}/api/notifications/stream`;
  let attempts = 0;
  while (!signal.aborted) {
    let retryAfterMs = 0;
    try {
      await readStream({
        url,
        token: token(),
        signal,
        idleMs: IDLE_MS,
        onEvent(event) {
          attempts = 0;
          publish(event);
        },
      });
    } catch (error) {
      // Other failures only mean trying again: the inbox works without the stream.
      if (error instanceof ApiProblem) {
        if (error.status === 403) return;
        if (error.status === 429) retryAfterMs = (error.retryAfterSeconds ?? 0) * 1000;
      }
    }
    await pause(Math.max(retryAfterMs, backOffMs(attempts++)), signal);
  }
}

function backOffMs(attempts: number) {
  const longest = Math.min(MAX_RETRY_MS, FIRST_RETRY_MS * 2 ** attempts);
  // Jitter keeps browsers from all returning at once after a restart.
  return longest * (0.8 + 0.2 * Math.random());
}

function pause(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve) => {
    if (signal.aborted) return resolve();
    const finish = () => {
      clearTimeout(timer);
      signal.removeEventListener("abort", finish);
      resolve();
    };
    const timer = setTimeout(finish, ms);
    signal.addEventListener("abort", finish);
  });
}
