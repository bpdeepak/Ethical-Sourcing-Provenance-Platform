import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook, waitFor } from "@testing-library/react";
import { http, HttpResponse } from "msw";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { server } from "@/test/setup";
import { useDirectory } from "./useDirectory";

const entries = [
  {
    id: "SUP-1",
    name: "Green Valley",
    country: "IN",
    sites: [{ id: "s-1", name: "Farm", kind: "FARM", latitude: 0, longitude: 0 }],
  },
];

function wrapper({ children }: { children: ReactNode }) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return <QueryClientProvider client={client}>{children}</QueryClientProvider>;
}

describe("useDirectory", () => {
  it("resolvesSupplierAndSiteNames", async () => {
    let query = "";
    server.use(
      http.get("*/api/suppliers/directory", ({ request }) => {
        query = new URL(request.url).search;
        return HttpResponse.json(entries);
      }),
    );
    const { result } = renderHook(() => useDirectory(["SUP-1", "SUP-1"]), { wrapper });
    expect(result.current.supplierName("SUP-1")).toBeNull();
    await waitFor(() => expect(result.current.supplierName("SUP-1")).toBe("Green Valley"));
    expect(result.current.siteName("s-1")).toBe("Farm");
    expect(result.current.siteName("nope")).toBeNull();
    expect(query).toBe("?ids=SUP-1");
  });

  it("skipsTheRequestForAnEmptyIdList", () => {
    const { result } = renderHook(() => useDirectory([]), { wrapper });
    expect(result.current.entries).toEqual([]);
  });
});
