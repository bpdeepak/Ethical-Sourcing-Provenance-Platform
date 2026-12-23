import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { makeAuth } from "@/test/fakeAuth";
import { server } from "@/test/setup";
import { EmailSettings } from "./EmailSettings";

const current = vi.hoisted(() => ({ auth: {} as unknown }));
vi.mock("react-oidc-context", () => ({ useAuth: () => current.auth }));

let sent: unknown[];
let stored: { emailEnabled: boolean; minSeverity: string | null };

beforeEach(() => {
  sent = [];
  stored = { emailEnabled: true, minSeverity: "HIGH" };
  server.use(
    http.get("*/api/notifications/preferences", () => HttpResponse.json(stored)),
    http.put("*/api/notifications/preferences", async ({ request }) => {
      sent.push(await request.json());
      return HttpResponse.json(sent.at(-1) as object);
    }),
  );
});

function show(role: string) {
  current.auth = makeAuth({ roles: [role] });
  render(
    <QueryClientProvider
      client={new QueryClient({ defaultOptions: { queries: { retry: false } } })}
    >
      <EmailSettings />
    </QueryClientProvider>,
  );
  return screen.findByRole<HTMLInputElement>("checkbox", {
    name: "Also send notifications by email",
  });
}

const severity = () =>
  screen.queryByRole<HTMLSelectElement>("combobox", {
    name: "Minimum severity for alert emails",
  });
const save = () => screen.getByRole<HTMLButtonElement>("button", { name: "Save" });

describe("EmailSettings", () => {
  it("officerChoosesTheMinimumSeverity", async () => {
    const email = await show("officer");
    expect(email.checked).toBe(true);
    expect(screen.getByText("To asha@demo.esp")).toBeInTheDocument();
    expect(severity()!.value).toBe("HIGH");
    fireEvent.change(severity()!, { target: { value: "CRITICAL" } });
    // Screen readers only announce what is put into a region that was already there.
    const region = screen.getByRole("status");
    expect(region).toBeEmptyDOMElement();
    fireEvent.click(save());
    await waitFor(() => expect(region).toHaveTextContent("Saved"));
    expect(sent).toEqual([{ emailEnabled: true, minSeverity: "CRITICAL" }]);
  });

  it("severityIsUsableOnlyWhileEmailIsOn", async () => {
    const email = await show("officer");
    fireEvent.click(email);
    expect(severity()!).toBeDisabled();
    fireEvent.click(email);
    expect(severity()!).toBeEnabled();
  });

  it.each(["supplier", "auditor"])("a %s has no severity choice", async (role) => {
    stored = { emailEnabled: false, minSeverity: null };
    const email = await show(role);
    expect(severity()).not.toBeInTheDocument();
    fireEvent.click(email);
    fireEvent.click(save());
    await waitFor(() => expect(sent).toEqual([{ emailEnabled: true, minSeverity: null }]));
  });

  it("aFailedSaveKeepsTheChoices", async () => {
    server.use(
      http.put("*/api/notifications/preferences", () =>
        HttpResponse.json({ status: 500, title: "Not saved" }, { status: 500 }),
      ),
    );
    const email = await show("officer");
    fireEvent.change(severity()!, { target: { value: "LOW" } });
    fireEvent.click(save());
    expect(await screen.findByText("Not saved")).toBeInTheDocument();
    expect(severity()!.value).toBe("LOW");
    expect(email.checked).toBe(true);
    expect(screen.queryByText("Saved")).not.toBeInTheDocument();
  });
});
