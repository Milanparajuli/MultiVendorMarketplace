import { cookies } from "next/headers";
import { getSite } from "@/lib/auth/session.server";
import { ACCESS_COOKIE, DEVICE_COOKIE } from "@/lib/auth/session-cookies.server";
import { gatewayJson } from "./gateway.server";

/**
 * A GET to the API as the signed-in user, for server layouts that decide what to render (the proxy has already
 * renewed the access token). Returns null when signed out, refused or unreachable.
 */
export async function getAsUser<T>(path: string): Promise<T | null> {
  const jar = await cookies();
  const accessToken = jar.get(ACCESS_COOKIE)?.value;
  if (!accessToken) return null;
  try {
    const { payload } = await gatewayJson<T>(path, "GET", undefined, { site: await getSite(), accessToken, deviceId: jar.get(DEVICE_COOKIE)?.value });
    return payload?.status ? payload.data : null;
  } catch {
    return null;
  }
}
