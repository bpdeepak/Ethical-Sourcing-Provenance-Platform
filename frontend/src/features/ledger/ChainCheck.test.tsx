import { QueryClient } from "@tanstack/react-query";
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse, type JsonBodyType } from "msw";
import { describe, expect, it } from "vitest";
import { QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { queryClient as appClientDefaults } from "@/api/queryClient";
import { renderWithClient } from "@/test/renderWithClient";
import { uuid } from "@/test/fixtures";
import { server } from "@/test/setup";
import { ChainCheck } from "./ChainCheck";

const verify = (body: JsonBodyType, init?: ResponseInit) =>
  server.use(http.get("*/api/provenance/assets/:id/verify", () => HttpResponse.json(body, init)));

describe("ChainCheck", () => {
  it("okShowsCountAndTime", async () => {
    verify({ valid: true, eventsChecked: 13 });
    renderWithClient(<ChainCheck assetId={uuid(1)} />);
    expect(await screen.findByText("Chain check passed")).toBeInTheDocument();
    expect(screen.getByText(/Checked \d{2}:\d{2}/)).toHaveTextContent("13 events");
  });

  it("brokenNamesFirstEventAndReason", async () => {
    verify({
      valid: false,
      eventsChecked: 13,
      firstBroken: { eventId: "3f9a1c2e-0000-4000-8000-000000000000", reason: "HASH_MISMATCH" },
    });
    renderWithClient(<ChainCheck assetId={uuid(1)} />);
    expect(await screen.findByText("Chain check failed")).toBeInTheDocument();
    expect(
      screen.getByText("Event 3f9a1c2e: contents changed after it was recorded"),
    ).toBeInTheDocument();
  });

  it("hiddenCountReadsWithoutNumber", async () => {
    verify({ valid: true, eventsChecked: null });
    renderWithClient(<ChainCheck assetId={uuid(1)} />);
    expect(await screen.findByText(/Chain intact/)).toBeInTheDocument();
    expect(screen.queryByText(/\d+ events/)).not.toBeInTheDocument();
  });

  it("showsFiniteCheckingStateThenReverifies", async () => {
    let calls = 0;
    server.use(
      http.get("*/api/provenance/assets/:id/verify", () => {
        calls += 1;
        return HttpResponse.json({ valid: true, eventsChecked: 2 });
      }),
    );
    renderWithClient(<ChainCheck assetId={uuid(1)} />);
    expect(screen.getByRole("button", { name: "Checking chain…" })).toBeDisabled();
    await screen.findByText("Chain check passed");
    await userEvent.click(screen.getByRole("button", { name: "Re-verify" }));
    await screen.findByText("Chain check passed");
    expect(calls).toBe(2);
  });

  it("traceTimeoutShowsRetry", async () => {
    verify(
      {
        type: "https://errors.ethicalsource.dev/trace-timeout",
        title: "Trace timed out",
        status: 503,
        detail: "The chain is taking too long to check.",
      },
      { status: 503, headers: { "content-type": "application/problem+json", "retry-after": "5" } },
    );
    renderWithClient(<ChainCheck assetId={uuid(1)} />);
    expect(await screen.findByText("The chain is taking too long to check.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Retry" })).toBeEnabled();
    expect(screen.queryByText("Checking chain…")).not.toBeInTheDocument();
    verify({ valid: true, eventsChecked: 1 });
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    expect(await screen.findByText("Chain check passed")).toBeInTheDocument();
  });

  it("doesNotRetryOnItsOwn", async () => {
    let calls = 0;
    server.use(
      http.get("*/api/provenance/assets/:id/verify", () => {
        calls += 1;
        return HttpResponse.json(
          { type: "about:blank", title: "Trace timed out", status: 503 },
          { status: 503, headers: { "content-type": "application/problem+json" } },
        );
      }),
    );
    // The app's own client retries 503 twice; the user has Re-verify, so this query opts out.
    const client = new QueryClient({
      defaultOptions: { queries: { retry: appClientDefaults.getDefaultOptions().queries?.retry } },
    });
    render(
      <QueryClientProvider client={client}>
        <ChainCheck assetId={uuid(1)} />
      </QueryClientProvider>,
    );
    expect(await screen.findByText("Chain check did not finish")).toBeInTheDocument();
    expect(calls).toBe(1);
  });

  it("failedToRunUsesAnAlertIconNotAClock", async () => {
    verify({ title: "Boom", status: 500 }, { status: 500 });
    const { container } = renderWithClient(<ChainCheck assetId={uuid(1)} />);
    await screen.findByText("Chain check did not finish");
    expect(
      container.querySelector("h2")?.parentElement?.previousElementSibling?.querySelector("svg"),
    ).toHaveClass("lucide-circle-alert");
  });

  it("failedStripMarksTheBrokenEventFromTheAssetsOwnEvents", async () => {
    verify({
      valid: false,
      eventsChecked: 9,
      firstBroken: { eventId: uuid(22), reason: "PREV_HASH_MISMATCH" },
    });
    const events = [uuid(21), uuid(22), uuid(23)].map((eventId) => ({ eventId }));
    renderWithClient(<ChainCheck assetId={uuid(1)} events={events} />);
    expect(await screen.findByText("Chain check failed at event 2")).toBeInTheDocument();
    expect(
      screen.getByRole("group", { name: "3 ledger events, link 2 of 3 broken" }),
    ).toBeVisible();
  });

  it("failedWithoutAMatchingEventShowsNoStrip", async () => {
    verify({
      valid: false,
      eventsChecked: 9,
      firstBroken: { eventId: uuid(77), reason: "HASH_MISMATCH" },
    });
    renderWithClient(<ChainCheck assetId={uuid(1)} events={[{ eventId: uuid(21) }]} />);
    expect(await screen.findByText("Chain check failed")).toBeInTheDocument();
    expect(screen.queryByRole("group")).not.toBeInTheDocument();
  });
});
