import { type NextRequest, NextResponse } from "next/server";
import { AUTH_ROUTES, PRIVATE_PREFIXES, privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { ACCESS_COOKIE, clearSessionCookies, DEVICE_COOKIE, REFRESH_COOKIE, setSessionCookies } from "@/lib/auth/session-cookies.server";
import { refreshSession } from "@/lib/auth/token-refresh.server";
import { SITE_PROTOCOL } from "@/config/site";
import { resolveSite, type Site } from "@/lib/site/site";

/** Paths each kind of site serves; anything else goes to the site's home. */
const PLATFORM_PATHS = ["/platform", publicRoutePath.login, publicRoutePath.forgotPassword];

export async function proxy(request: NextRequest): Promise<NextResponse> {
  const site = resolveSite(request.headers.get("host"));
  const { pathname } = request.nextUrl;
  const home = siteHome(site);

  if (site.kind === "root") {
    return pathname === "/" ? NextResponse.rewrite(new URL(publicRoutePath.welcome, request.url)) : redirect(request, "/");
  }
  if (site.kind === "platform" && !PLATFORM_PATHS.some((p) => matches(pathname, p))) return redirect(request, home);
  if (site.kind !== "platform" && matches(pathname, "/platform")) return redirect(request, home);

  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  const signedIn = Boolean(refreshToken);
  if (!signedIn && PRIVATE_PREFIXES.some((p) => matches(pathname, p))) {
    const login = siteUrl(request, publicRoutePath.login);
    login.searchParams.set("callbackUrl", pathname + request.nextUrl.search);
    return NextResponse.redirect(login);
  }
  if (signedIn && AUTH_ROUTES.includes(pathname)) return redirect(request, home);

  // The access token lasts 15 minutes; renew it here so the page renders with a valid session.
  if (refreshToken && !request.cookies.get(ACCESS_COOKIE)) {
    const result = await refreshSession(refreshToken, {
      site,
      deviceId: request.cookies.get(DEVICE_COOKIE)?.value,
      forwardedFor: request.headers.get("x-forwarded-for"),
    });
    if (result.ok) {
      request.cookies.set(ACCESS_COOKIE, result.pair.accessToken);
      request.cookies.set(REFRESH_COOKIE, result.pair.refreshToken);
      const response = NextResponse.next({ request: { headers: request.headers } });
      setSessionCookies(response, result.pair);
      return response;
    }
    if (result.signedOut) {
      const response = PRIVATE_PREFIXES.some((p) => matches(pathname, p))
        ? NextResponse.redirect(siteUrl(request, publicRoutePath.login))
        : NextResponse.next();
      clearSessionCookies(response);
      return response;
    }
  }
  return NextResponse.next();
}

function siteHome(site: Site): string {
  return site.kind === "platform" ? privateRoutePath.platform.overview : publicRoutePath.home;
}

function matches(pathname: string, prefix: string): boolean {
  return pathname === prefix || pathname.startsWith(`${prefix}/`);
}

function redirect(request: NextRequest, path: string): NextResponse {
  return NextResponse.redirect(siteUrl(request, path));
}

/**
 * An address on the site the browser asked for. request.url carries the server's own listen address, which loses
 * the marketplace's sub-domain or custom domain, so build it from the Host header (already used to pick the site).
 */
function siteUrl(request: NextRequest, path: string): URL {
  const host = request.headers.get("host");
  try {
    if (host) return new URL(path, `${SITE_PROTOCOL}://${host}`);
  } catch {
    // A malformed Host header: fall back to the server's address.
  }
  return new URL(path, request.url);
}

export const config = {
  matcher: ["/((?!api|_next/static|_next/image|favicon.ico|.*\\.(?:png|jpg|jpeg|svg|webp|ico|txt)$).*)"],
};
