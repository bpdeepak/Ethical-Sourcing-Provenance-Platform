# 0028. Live updates over Server-Sent Events, with the inbox as the truth

Date: 2026-12-23
Status: accepted

## Context

The browser should show a new notification without a reload. Connections drop, the service may run as several
replicas, and three proxies (nginx, the gateway, Envoy) can sit between browser and service.

## Decision

`GET /api/notifications/stream` is a Server-Sent Events stream. It only tells the browser that something
arrived; the inbox in Postgres is the record.

- **Events:** `sync` with the unread count, sent on every connect, then `notification` with one inbox item. A
  comment is sent as a heartbeat after 15 s of silence. There is no `Last-Event-ID` replay, which can miss rows that
  commit out of order; `sync` tells the client to reload its inbox instead.
- **Several replicas:** the transaction that stores a row also calls `pg_notify`. Each replica `LISTEN`s on one
  connection outside the pool, and sends `sync` to all its streams when that connection is re-established.
- **One writer per stream.** A virtual thread owns each emitter; other threads only queue a signal or ask it to
  close, which avoids the deadlock in Spring Framework
  [#33421](https://github.com/spring-projects/spring-framework/issues/33421). A stream whose 100-signal queue
  overflows is closed.
- **Limit:** 5 streams per user per replica, then 429 `too-many-streams` with `Retry-After: 30`.
- **Auth:** the bearer token goes in the header, never in the URL. The server ends the stream when the token
  expires (15 min).
- **Left to the client** ([ADR 0030](0030-one-live-stream-per-browser.md)): reload the inbox after each `sync`, open
  the stream with `fetch` (`EventSource` cannot send the header), and reconnect with a fresh token when the stream
  ends.
- **Proxies:**

| Hop | Problem | Setting |
| --- | --- | --- |
| nginx (frontend) | buffers responses; 60 s read timeout | response header `X-Accel-Buffering: no`; the heartbeat |
| Gateway | 5 connections per upstream, so a sixth stream would hang | pool of 200 per upstream, 500 in total |
| Gateway | 30 s read timeout, between reads | the heartbeat; event streams are already flushed |
| Gateway | the HTTP client retried 429 and 503 itself, waiting out `Retry-After` | answers are passed on; lost connections are still retried |
| Gateway | closing a response reads it to its end, so a stream outlived its reader | an event stream's upstream connection is discarded |
| Envoy Gateway (kind) | cuts a request at about 15 s | `HTTPRoute` rule for the stream path with `timeouts.request: 0s` |

## Alternatives

- **WebSocket:** two-way traffic is not needed, and it needs its own authentication and proxy setup.
- **Polling:** simplest, but either late or wasteful.
- **Redis pub/sub between replicas:** not transactional with the row.
- **One Kafka consumer group per replica:** abandoned groups must be cleaned up.

## Consequences

- Good: a dropped connection loses nothing, because the client reloads its inbox on `sync`.
- A client that stops reading keeps its slot until the write times out (about 60 s, Tomcat's default, not
  measured).
- The open streams of all users share the gateway pool with that upstream's ordinary requests. At 200 open
  streams per gateway, further requests to this service wait for a pooled connection (httpclient5's default is
  3 minutes) instead of failing.
- A closed stream is noticed only when a heartbeat write fails, first by the gateway and then by the service, so
  its slot stays taken for about 40 s after the tab that holds it is closed or reloaded. About five quick reloads of
  that tab can give a 429, which the client retries quietly.
- The Envoy rule can only be proven by CI's kind run, which keeps a stream open for more than 15 s. kind does
  not run on the development machine.
- Over HTTP/1.1 a browser allows about 6 connections per site, so the app shares one stream between tabs, which
  also passes on that something was marked as read ([ADR 0030](0030-one-live-stream-per-browser.md)).
