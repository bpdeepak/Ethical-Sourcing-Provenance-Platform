# 0001. Record architecture decisions

Date: 2026-12-12
Status: accepted

## Context

This is a portfolio project rebuilt in phases. Choices such as build tool, auth model and
messaging are easy to forget or to second-guess later, and a reviewer reading the repo cannot see
the reasoning behind them from code alone.

## Decision

Each significant decision gets a short ADR in `docs/adr/`, numbered sequentially, using the
MADR-lite template in `0000-template.md` (Context / Decision / Alternatives / Consequences).
ADRs are immutable once accepted; a change of mind is a new ADR that supersedes the old one.

## Alternatives

- Wiki or Notion pages: drift away from the code and are not versioned with it.
- Long README sections: hard to link to and hard to see when a decision changed.
- Full MADR template: more ceremony than a solo project needs.

## Consequences

- Decisions are reviewed in the same pull request as the code that implements them.
- Writing the Alternatives section forces a real comparison before committing to a choice.
- A small ongoing cost: every non-trivial choice needs a few paragraphs.
