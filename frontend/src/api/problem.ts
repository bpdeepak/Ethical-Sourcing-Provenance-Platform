/** RFC 9457 problem+json from the gateway and services, as a throwable error. */
export class ApiProblem extends Error {
  readonly status: number;
  readonly type: string;
  readonly title: string;
  readonly detail?: string;
  readonly reasons?: string[];
  readonly retryAfterSeconds?: number;

  constructor(init: {
    status: number;
    type?: string;
    title?: string;
    detail?: string;
    reasons?: string[];
    retryAfterSeconds?: number;
  }) {
    const title = init.title ?? `Request failed (${init.status})`;
    super(init.detail ?? title);
    this.name = "ApiProblem";
    this.status = init.status;
    this.type = init.type ?? "about:blank";
    this.title = title;
    this.detail = init.detail;
    this.reasons = init.reasons;
    this.retryAfterSeconds = init.retryAfterSeconds;
  }
}

function parseRetryAfter(value: string | null): number | undefined {
  if (!value || !/^\d+$/.test(value.trim())) return undefined;
  return Number(value);
}

export async function problemFromResponse(response: Response): Promise<ApiProblem> {
  const retryAfterSeconds = parseRetryAfter(response.headers.get("retry-after"));
  let body: Record<string, unknown> = {};
  if (response.headers.get("content-type")?.includes("json")) {
    try {
      body = (await response.clone().json()) as Record<string, unknown>;
    } catch {
      // A malformed error body still deserves the status-based problem below.
    }
  }
  const text = (v: unknown) => (typeof v === "string" ? v : undefined);
  const reasons = Array.isArray(body.reasons) ? body.reasons.map(String) : undefined;
  return new ApiProblem({
    status: response.status,
    type: text(body.type),
    title: text(body.title),
    detail: text(body.detail),
    reasons,
    retryAfterSeconds,
  });
}
