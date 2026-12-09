import { type NextRequest, NextResponse } from "next/server";
import { gatewayFetch, type GatewayContext } from "@/lib/gateway/gateway.server";
import {
  ACCESS_COOKIE, clearSessionCookies, DEVICE_COOKIE, newDeviceId, REFRESH_COOKIE,
  setDeviceCookie, setSessionCookies, type TokenPair, tokenPairFrom,
} from "@/lib/auth/session-cookies.server";
import { refreshSession } from "@/lib/auth/token-refresh.server";
import { resolveSite } from "@/lib/site/site";

/**
 * The browser's only way to the API: /api/gw/<path> → gateway /api/v1/<path>. Same origin, so no CORS on any
 * marketplace's host; it adds the marketplace and the session from httpOnly cookies, refreshes an expired session
 * once, and keeps tokens out of responses (sign-in answers carry only the user).
 */
const SIGN_IN = new Set(["auth/login", "auth/register"]);
const RETURNED_HEADERS = ["content-type", "x-request-id", "retry-after", "idempotent-replayed", "cache-control"];

async function handle(request: NextRequest, ctx: RouteContext<"/api/gw/[...path]">): Promise<NextResponse> {
  const { path } = await ctx.params;
  const route = path.join("/");
  const site = resolveSite(request.headers.get("host"));
  if (site.kind === "root") return envelope(404, "NOT_FOUND", "There is no marketplace at this address.");

  const knownDevice = request.cookies.get(DEVICE_COOKIE)?.value;
  const base: GatewayContext = { site, deviceId: knownDevice ?? newDeviceId(), forwardedFor: request.headers.get("x-forwarded-for") };
  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  let accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  let renewed: TokenPair | null = null;
  let signedOut = false;

  const renew = async (): Promise<boolean> => {
    if (!refreshToken) return false;
    const result = await refreshSession(refreshToken, base);
    if (result.ok) {
      renewed = result.pair;
      accessToken = result.pair.accessToken;
      return true;
    }
    signedOut = result.signedOut;
    return false;
  };

  if (route === "auth/refresh") {
    const ok = await renew();
    return finish(ok ? envelope(200, "SUCCESS", "Session refreshed.") : envelope(401, "UNAUTHORIZED", "Please sign in again."), renewed, !ok, base, knownDevice);
  }
  const isSignIn = SIGN_IN.has(route);
  const isLogout = route === "auth/logout";
  if (!accessToken && !isSignIn && !isLogout) await renew();

  let body: BodyInit | null = request.method === "GET" || request.method === "HEAD" ? null : await request.arrayBuffer();
  if (isLogout) body = JSON.stringify({ refreshToken: refreshToken ?? "signed-out" });
  const target = `/api/v1/${path.map(encodeURIComponent).join("/")}${request.nextUrl.search}`;
  const call = () => gatewayFetch(target, request.method, body, { ...base, accessToken: isSignIn ? undefined : accessToken }, request.headers);

  let upstream: Response;
  try {
    upstream = await call();
    if (upstream.status === 401 && !isSignIn && !isLogout && !renewed && (await renew())) upstream = await call();
  } catch {
    return envelope(503, "SERVICE_UNAVAILABLE", "The service is not reachable right now. Please try again shortly.");
  }

  let text = await upstream.text();
  if (isSignIn && upstream.ok) {
    const json = JSON.parse(text) as BackendSuccessResponse<Record<string, unknown>>;
    renewed = tokenPairFrom(json.data);
    text = JSON.stringify({ ...json, data: { user: json.data.user } });
  }
  const response = new NextResponse(text || null, { status: upstream.status });
  for (const name of RETURNED_HEADERS) {
    const value = upstream.headers.get(name);
    if (value) response.headers.set(name, value);
  }
  return finish(response, renewed, signedOut || isLogout, base, knownDevice);
}

function finish(response: NextResponse, renewed: TokenPair | null, clear: boolean, ctx: GatewayContext, knownDevice?: string): NextResponse {
  if (renewed) setSessionCookies(response, renewed);
  else if (clear) clearSessionCookies(response);
  if (!knownDevice && ctx.deviceId) setDeviceCookie(response, ctx.deviceId);
  response.headers.set("Cache-Control", "no-store");
  return response;
}

function envelope(status: number, code: string, message: string): NextResponse {
  const ok = status < 400;
  return NextResponse.json(
    { status: ok, code, message, data: null, errors: null, timestamp: new Date().toISOString(), traceId: crypto.randomUUID() },
    { status },
  );
}

export const GET = handle;
export const POST = handle;
export const PUT = handle;
export const PATCH = handle;
export const DELETE = handle;
