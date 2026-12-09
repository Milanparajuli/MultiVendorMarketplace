import type { NextResponse } from "next/server";
import { SITE_PROTOCOL } from "@/config/site";

/**
 * The session lives only in httpOnly cookies set by this app's server, one set per host (so each marketplace and
 * the platform console has its own sign-in). Page scripts never see a token.
 */
export const ACCESS_COOKIE = "mvm_at";
export const REFRESH_COOKIE = "mvm_rt";
export const DEVICE_COOKIE = "mvm_did";
/** Readable by page scripts and holds no secret: only says a session exists, so pages know whether to load the user. */
export const SESSION_HINT_COOKIE = "mvm_s";

export interface TokenPair {
  accessToken: string;
  /** seconds */
  expiresIn: number;
  refreshToken: string;
  /** seconds */
  refreshExpiresIn: number;
}

const base = { httpOnly: true, sameSite: "lax" as const, path: "/", secure: SITE_PROTOCOL === "https" };

export function setSessionCookies(response: NextResponse, pair: TokenPair): void {
  // The access cookie expires a little early, so an almost-expired token is refreshed rather than sent.
  response.cookies.set(ACCESS_COOKIE, pair.accessToken, { ...base, maxAge: Math.max(pair.expiresIn - 30, 1) });
  response.cookies.set(REFRESH_COOKIE, pair.refreshToken, { ...base, maxAge: pair.refreshExpiresIn });
  response.cookies.set(SESSION_HINT_COOKIE, "1", { ...base, httpOnly: false, maxAge: pair.refreshExpiresIn });
}

export function clearSessionCookies(response: NextResponse): void {
  response.cookies.set(ACCESS_COOKIE, "", { ...base, maxAge: 0 });
  response.cookies.set(REFRESH_COOKIE, "", { ...base, maxAge: 0 });
  response.cookies.set(SESSION_HINT_COOKIE, "", { ...base, httpOnly: false, maxAge: 0 });
}

/** A random id per browser, sent as X-Device-Id so the account's device list and sign-in history work. */
export function newDeviceId(): string {
  return `web-${crypto.randomUUID()}`;
}

export function setDeviceCookie(response: NextResponse, deviceId: string): void {
  response.cookies.set(DEVICE_COOKIE, deviceId, { ...base, maxAge: 60 * 60 * 24 * 730 });
}

/** Reads the token pair from a sign-in, registration or refresh response's `data`; null if it is not one. */
export function tokenPairFrom(data: unknown): TokenPair | null {
  if (typeof data !== "object" || data === null) return null;
  const d = data as Record<string, unknown>;
  if (typeof d.accessToken !== "string" || typeof d.refreshToken !== "string") return null;
  return {
    accessToken: d.accessToken,
    expiresIn: typeof d.expiresIn === "number" ? d.expiresIn : 900,
    refreshToken: d.refreshToken,
    refreshExpiresIn: typeof d.refreshExpiresIn === "number" ? d.refreshExpiresIn : 604_800,
  };
}
