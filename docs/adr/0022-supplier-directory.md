# 0022. A supplier directory for names across suppliers

Date: 2026-12-13
Status: accepted

## Context

Provenance stores supplier and site ids only. The ship form needs a consignee picker, and the trace needs
names and places. A supplier user cannot list other suppliers (`GET /api/suppliers` is officer and auditor
only), because a supplier must not see another's status, trust score or contacts.

## Decision

`GET /api/suppliers/directory` in the supplier service, open to every signed-in role.

- **What it returns.** Supplier id, name, country, and sites (id, name, kind, latitude, longitude). No status,
  trust score, contacts or certificates.
- **Which suppliers.** Approved and banned. Banned ones stay so that old trace steps keep their names. Pending
  and rejected suppliers are left out.
- **Bounds.** At most 200 entries. An optional `ids` filter takes at most 100 ids, and `q` is a case-insensitive
  substring on the name with LIKE wildcards escaped.
- **Names never back-fill redactions.** When provenance returns null for a field a former holder may not see,
  the screen shows "Not visible to you". It does not look the value up in the directory. A name that cannot be
  resolved shows the id in mono, not a blank.
- **Client side join.** The SPA joins names onto ids itself.

## Alternatives

- **Gateway composes trace and names.** Real backend-for-frontend code for one screen. The parent spec keeps
  that for pages that need two services, which the public journey page will.
- **Provenance stores names.** Copies supplier data into the ledger service, and the copy goes stale on rename.
- **Let suppliers call `GET /api/suppliers`.** Leaks status and trust score.

## Consequences

- Good: one place decides what one supplier may know about another.
- Good: small and cacheable.
- Bad: a name is public to every signed-in user once the supplier is approved, which is what the picker needs.
- Bad: past 200 suppliers the unfiltered list truncates, so the picker must search with `q`.
