import createClient, { type Middleware } from "openapi-fetch";
import { loadConfig } from "@/config";
import type { paths as CompliancePaths } from "./compliance";
import type { paths as NotificationPaths } from "./notification";
import type { paths as ProvenancePaths } from "./provenance";
import { problemFromResponse } from "./problem";
import type { paths as SupplierPaths } from "./supplier";

let accessToken: () => string | undefined = () => undefined;

/** The auth provider registers where the current access token comes from. */
export function setAccessTokenSource(source: () => string | undefined) {
  accessToken = source;
}

/** For requests that cannot go through the clients below, such as the live stream. */
export function currentAccessToken() {
  return accessToken();
}

const middleware: Middleware = {
  onRequest({ request }) {
    const token = accessToken();
    if (token) request.headers.set("Authorization", `Bearer ${token}`);
    request.headers.set("X-Request-Id", crypto.randomUUID());
    return request;
  },
  async onResponse({ response }) {
    if (!response.ok) throw await problemFromResponse(response);
    return undefined;
  },
};

// Generated paths already start with /api, so only the origin goes in baseUrl.
export function apiOrigin() {
  const { apiBase } = loadConfig();
  return new URL(apiBase.replace(/\/api\/?$/, "") || "/", window.location.origin).origin;
}

// Resolve fetch per call so test servers installed after import still intercept.
const options = () => ({ baseUrl: apiOrigin(), fetch: (r: Request) => globalThis.fetch(r) });

function withMiddleware<C extends { use(...m: Middleware[]): void }>(client: C): C {
  client.use(middleware);
  return client;
}

export const supplierApi = withMiddleware(createClient<SupplierPaths>(options()));
export const provenanceApi = withMiddleware(createClient<ProvenancePaths>(options()));
export const complianceApi = withMiddleware(createClient<CompliancePaths>(options()));
export const notificationApi = withMiddleware(createClient<NotificationPaths>(options()));
