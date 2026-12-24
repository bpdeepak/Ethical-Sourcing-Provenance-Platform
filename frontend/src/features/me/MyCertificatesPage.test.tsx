import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { http, HttpResponse } from "msw";
import { expect, it } from "vitest";
import { problem } from "@/test/auditStub";
import { server } from "@/test/setup";
import { MyCertificatesPage } from "./MyCertificatesPage";

it("keepsTheOpenFormWhenARefreshFails", async () => {
  server.use(
    http.get("*/api/suppliers/me", () =>
      HttpResponse.json({ userId: "u-1", roles: ["supplier"], supplierId: "SUP-007" }),
    ),
    http.get("*/api/suppliers/SUP-007/certificates", () => HttpResponse.json([])),
  );
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const user = userEvent.setup();
  render(
    <QueryClientProvider client={client}>
      <MyCertificatesPage />
    </QueryClientProvider>,
  );
  await user.click(await screen.findByRole("button", { name: "Submit certificate" }));
  await user.type(screen.getByLabelText("Issuer"), "Control Union");
  server.use(http.get("*/api/suppliers/me", () => problem(502, "Bad gateway", "Try again.")));
  await client.invalidateQueries({ queryKey: ["me"] });
  expect(await screen.findByText("Bad gateway")).toBeInTheDocument();
  expect(screen.getByLabelText("Issuer")).toHaveValue("Control Union");
});
