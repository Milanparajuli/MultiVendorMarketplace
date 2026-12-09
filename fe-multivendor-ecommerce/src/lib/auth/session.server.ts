import { cookies, headers } from "next/headers";
import { resolveSite, type Site } from "@/lib/site/site";
import { roleSchema, type Role } from "./session-user";
import { ACCESS_COOKIE, REFRESH_COOKIE } from "./session-cookies.server";

export interface ServerSession {
  userId: string;
  roles: Role[];
}

/**
 * Who is signed in, read from the access token's claims for routing decisions only (which area to show). The
 * token is not verified here; the API verifies it on every call, so a forged cookie gains nothing.
 */
export async function getServerSession(): Promise<ServerSession | null> {
  const jar = await cookies();
  const token = jar.get(ACCESS_COOKIE)?.value;
  if (!token) return null;
  try {
    const payload = JSON.parse(Buffer.from(token.split(".")[1] ?? "", "base64url").toString("utf8")) as { sub?: unknown; roles?: unknown };
    const roles = Array.isArray(payload.roles) ? payload.roles.flatMap((r) => (roleSchema.safeParse(r).success ? [r as Role] : [])) : [];
    return typeof payload.sub === "string" ? { userId: payload.sub, roles } : null;
  } catch {
    return null;
  }
}

export async function hasSessionCookie(): Promise<boolean> {
  return (await cookies()).has(REFRESH_COOKIE);
}

/** The site this request is for (platform console, a marketplace, a custom domain or the root). */
export async function getSite(): Promise<Site> {
  return resolveSite((await headers()).get("host"));
}
