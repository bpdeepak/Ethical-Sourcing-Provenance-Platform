import { expect, type BrowserContext, type Page } from "@playwright/test";

const isStream = (url: string) => new URL(url).pathname === "/api/notifications/stream";

/** Pages that asked for the live stream, in order; `opened` counts the ones that got it. */
export function watchStreams(context: BrowserContext) {
  const seen = { requests: [] as Page[], opened: 0 };
  context.on("request", (r) => {
    if (isStream(r.url())) seen.requests.push(r.frame().page());
  });
  context.on("response", (r) => {
    if (isStream(r.url()) && r.status() === 200) seen.opened++;
  });
  return seen;
}

/** A user may hold 5 streams, and the server notices a closed one only after some heartbeats. */
export async function waitUntilLive(streams: { opened: number }) {
  await expect.poll(() => streams.opened, { timeout: 80_000 }).toBeGreaterThan(0);
}
