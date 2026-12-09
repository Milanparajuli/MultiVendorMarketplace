import { type Site, tenantHeader } from "@/lib/site/site";

const API_BASE_URL = (process.env.API_BASE_URL ?? "http://localhost:8088").replace(/\/+$/, "");

export interface GatewayContext {
  site: Site;
  accessToken?: string;
  deviceId?: string;
  /** The visitor's address, so the gateway's sign-in rate limit counts people, not this server. */
  forwardedFor?: string | null;
}

/** Request headers a browser may pass through to the API; anything else it sends is dropped. */
const PASSED_THROUGH = ["content-type", "accept", "idempotency-key", "x-request-id"];

/**
 * Calls the gateway for a site, adding what only this server knows: which marketplace (X-Tenant, or the
 * custom domain as X-Forwarded-Host), the session's token, and the device id.
 */
export function gatewayFetch(path: string, method: string, body: BodyInit | null, ctx: GatewayContext, from?: Headers): Promise<Response> {
  const headers = new Headers({ Accept: "application/json", "X-Client-Platform": "web" });
  for (const name of PASSED_THROUGH) {
    const value = from?.get(name);
    if (value) headers.set(name, value);
  }
  const tenant = tenantHeader(ctx.site);
  if (tenant) headers.set("X-Tenant", tenant);
  if (ctx.site.kind === "custom") headers.set("X-Forwarded-Host", ctx.site.host);
  if (ctx.accessToken) headers.set("Authorization", `Bearer ${ctx.accessToken}`);
  if (ctx.deviceId) headers.set("X-Device-Id", ctx.deviceId);
  if (ctx.forwardedFor) headers.set("X-Forwarded-For", ctx.forwardedFor);
  return fetch(`${API_BASE_URL}${path}`, { method, headers, body, cache: "no-store", redirect: "manual" });
}

/** Sends JSON and reads the backend envelope; for server-side calls (pages, the proxy file). */
export async function gatewayJson<T>(path: string, method: string, body: unknown, ctx: GatewayContext): Promise<{ status: number; payload: BackendSuccessResponse<T> | BackendErrorResponse | null }> {
  const headers = new Headers(body === undefined ? {} : { "content-type": "application/json" });
  const response = await gatewayFetch(path, method, body === undefined ? null : JSON.stringify(body), ctx, headers);
  const text = await response.text();
  try {
    return { status: response.status, payload: text ? (JSON.parse(text) as BackendSuccessResponse<T> | BackendErrorResponse) : null };
  } catch {
    return { status: response.status, payload: null };
  }
}
