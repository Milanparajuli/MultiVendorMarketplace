import createMiddleware from "next-intl/middleware";
import { NextRequest, NextResponse } from "next/server";
import { PRIVATE_PATH_PREFIXES, publicRoutePath } from "@/router";
import { routing } from "@/i18n/routing";

const intlMiddleware = createMiddleware(routing);

export default function proxy(request: NextRequest) {
  const response = intlMiddleware(request);
  const pathname = request.nextUrl.pathname.replace(/^\/(en|ne)(?=\/|$)/, "") || "/";
  const isPrivate = PRIVATE_PATH_PREFIXES.some((prefix) => pathname.startsWith(prefix));
  if (isPrivate && !request.cookies.has("access_token")) {
    const login = new URL(publicRoutePath.login, request.url);
    login.searchParams.set("next", request.nextUrl.pathname);
    return NextResponse.redirect(login);
  }
  return response;
}

export const config = {
  matcher: ["/((?!api|_next|.*\\..*).*)"],
};
