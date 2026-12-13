import { http, HttpResponse } from "msw";
import { beforeEach, describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { supplierApi, setAccessTokenSource } from "./client";
import { ApiProblem } from "./problem";

// The snapshot wrongly lists CurrentUser as a required query param; undefined is dropped on the wire.
const callMe = () =>
  supplierApi.GET("/api/suppliers/me", { params: { query: { user: undefined as never } } });

beforeEach(() => setAccessTokenSource(() => "tok-123"));

describe("api client", () => {
  it("addsBearerAndRequestId", async () => {
    let seen: Headers | undefined;
    server.use(
      http.get("*/api/suppliers/me", ({ request }) => {
        seen = request.headers;
        return HttpResponse.json({});
      }),
    );
    await callMe();
    expect(seen?.get("authorization")).toBe("Bearer tok-123");
    expect(seen?.get("x-request-id")).toMatch(/^[0-9a-f-]{36}$/);
  });

  it("problemJsonBecomesApiProblem", async () => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json(
          {
            type: "https://errors.ethicalsource.dev/not-eligible",
            title: "Not eligible",
            status: 422,
            detail: "Supplier cannot take part",
            reasons: ["certificate expired", "supplier not approved"],
          },
          { status: 422, headers: { "content-type": "application/problem+json" } },
        ),
      ),
    );
    const err = await callMe().catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiProblem);
    expect(err).toMatchObject({
      status: 422,
      type: "https://errors.ethicalsource.dev/not-eligible",
      title: "Not eligible",
      detail: "Supplier cannot take part",
      reasons: ["certificate expired", "supplier not approved"],
    });
  });

  it("retryAfterIsParsed", async () => {
    server.use(
      http.get("*/api/suppliers/me", () =>
        HttpResponse.json(
          { type: "https://errors.ethicalsource.dev/trace-timeout", title: "Timeout", status: 503 },
          {
            status: 503,
            headers: { "retry-after": "5", "content-type": "application/problem+json" },
          },
        ),
      ),
    );
    const err = await callMe().catch((e: unknown) => e);
    expect(err).toBeInstanceOf(ApiProblem);
    expect((err as ApiProblem).retryAfterSeconds).toBe(5);
  });

  it("nonProblemErrorStillBecomesApiProblem", async () => {
    server.use(
      http.get("*/api/suppliers/me", () => new HttpResponse("bad gateway", { status: 502 })),
    );
    const err = await callMe().catch((e: unknown) => e);
    expect(err).toMatchObject({ status: 502, type: "about:blank" });
  });
});
