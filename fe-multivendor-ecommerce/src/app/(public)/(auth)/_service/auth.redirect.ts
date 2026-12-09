import { privateRoutePath, publicRoutePath } from "@/config/route-paths";
import { hasAnyRole, type SessionUser, STAFF_ROLES } from "@/lib/auth/session-user";

/** Only same-site paths; anything else ("//evil.com", "https://…") is ignored. */
function safeCallback(callbackUrl: string | null): string | null {
  return callbackUrl && callbackUrl.startsWith("/") && !callbackUrl.startsWith("//") ? callbackUrl : null;
}

/** Where to go after signing in: back where the user was sent from, else their own area. */
export function landingFor(user: SessionUser, callbackUrl: string | null): string {
  const back = safeCallback(callbackUrl);
  if (back) return back;
  if (hasAnyRole(user, "SUPER_ADMIN")) return privateRoutePath.platform.overview;
  if (hasAnyRole(user, ...STAFF_ROLES)) return privateRoutePath.admin.overview;
  return publicRoutePath.home;
}
