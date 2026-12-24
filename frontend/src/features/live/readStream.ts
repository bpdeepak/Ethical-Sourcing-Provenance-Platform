import { createParser, type EventSourceMessage } from "eventsource-parser";
import type { components } from "@/api/notification";
import { problemFromResponse } from "@/api/problem";

export type NotificationResponse = components["schemas"]["NotificationResponse"];

// Written by hand: OpenAPI describes the stream only as SseEmitter.
export type LiveEvent =
  | { type: "sync"; unread: number }
  | { type: "notification"; notification: NotificationResponse }
  | { type: "read" };

function toLiveEvent({ event, data }: EventSourceMessage): LiveEvent | undefined {
  try {
    const body = JSON.parse(data);
    if (event === "sync" && typeof body.unread === "number") {
      return { type: "sync", unread: body.unread };
    }
    if (event === "notification" && typeof body.kind === "string") {
      return { type: "notification", notification: body };
    }
  } catch {
    // One malformed event must not cost the connection; the next sync covers it.
  }
  return undefined;
}

type StreamOptions = {
  url: string;
  token: string | undefined;
  signal: AbortSignal;
  idleMs: number;
  onEvent: (event: LiveEvent) => void;
};

/** Resolves when the server ends the stream; rejects on a non-200 answer, silence or abort. */
export async function readStream({ url, token, signal, idleMs, onEvent }: StreamOptions) {
  const connection = new AbortController();
  const stop = () => connection.abort(signal.reason);
  if (signal.aborted) stop();
  signal.addEventListener("abort", stop);

  let idleTimer: ReturnType<typeof setTimeout> | undefined;
  const restartIdleTimer = () => {
    clearTimeout(idleTimer);
    idleTimer = setTimeout(
      () => connection.abort(new Error("The live stream went silent")),
      idleMs,
    );
  };

  try {
    restartIdleTimer();
    const response = await fetch(url, {
      cache: "no-store",
      headers: token ? { Authorization: `Bearer ${token}` } : {},
      signal: connection.signal,
    });
    if (response.status !== 200) throw await problemFromResponse(response);
    if (!response.body) return;

    const parser = createParser({
      onEvent(message) {
        const event = toLiveEvent(message);
        if (event) onEvent(event);
      },
    });
    const reader = response.body.getReader();
    const decoder = new TextDecoder();
    for (;;) {
      const { done, value } = await reader.read();
      if (done) return;
      restartIdleTimer();
      parser.feed(decoder.decode(value, { stream: true }));
    }
  } finally {
    clearTimeout(idleTimer);
    signal.removeEventListener("abort", stop);
    // Releases an unread body on every way out, or the server keeps the slot.
    connection.abort();
  }
}
