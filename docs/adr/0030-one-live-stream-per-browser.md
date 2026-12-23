# 0030. One live stream per browser, shared between tabs

Date: 2026-12-23
Status: accepted

## Context

The app has to read the stream of [ADR 0028](0028-live-updates-over-sse.md). A user often has several tabs open,
the service allows 5 streams per user, and over HTTP/1.1 a browser allows about 6 connections per site. The access
token lives in memory only (ADR 0020), and `EventSource` cannot send it.

## Decision

- **One tab holds the stream.** Every tab asks for the Web Lock `esp-stream:<userId>`. The holder reads the stream
  with `fetch` and `eventsource-parser`, and repeats each event on a `BroadcastChannel` of the same name. When that
  tab closes, the browser gives the lock to the next one, which opens its own stream and receives a new `sync`.
- **Reads are shared too:** a tab that marks something as read says so on the channel.
- **The token is never sent between tabs.** Each tab has its own, and only events cross the channel.
- **Events only invalidate queries.** No event data is written into the cache, so a missed or repeated event cannot
  show wrong data. Every event refreshes the inbox and the unread count; a notification also refreshes what its kind
  touches, and `sync` refreshes everything that may have been missed: alerts, audits, suppliers and `me`. The only
  direct use of event data is the short arrival message, shown in visible tabs.
- **A silent connection is dead after 45 s** (three missed heartbeats). After a laptop sleeps, a broken connection
  can otherwise look open.
- **Reconnecting is invisible.** The wait starts at 1 s and doubles up to 30 s, with up to 20% taken off as jitter,
  and starts again from 1 s once an event arrives. After a 429 it is at least `Retry-After`. A 403 stops the
  attempts. No stream error is shown, because the inbox loads by itself.
- **Freezing:** Chrome does not freeze a background tab that holds a Web Lock another tab is waiting for
  ([Energy Saver freezing](https://developer.chrome.com/blog/freezing-on-energy-saver)), so the holder keeps
  running while other tabs are open. A single hidden tab may freeze, and catches up through `sync`.

## Alternatives

- **One stream per tab:** simplest, but a sixth tab gets 429 and the open streams use up the browser's connections.
- **SharedWorker:** holds one connection naturally, but has no access to the in-memory token, so tabs would have to
  hand it over.
- **A leader-election library:** the Web Lock already is the election.

## Consequences

- Good: any number of tabs costs one stream.
- Web Locks need a secure context. `localhost` and `*.localhost` count as one; plain HTTP on another host does not.
- Another browser, profile or private window has its own stream.
- When the tab that holds the stream is closed or reloaded, its slot (a user has 5) stays taken for about 40 s, so
  several quick reloads of it can pause live updates for about 30 s. Closing any other tab costs nothing.
- A form that is already open is not updated; saving over someone else's change gets a 409 and offers a reload.
