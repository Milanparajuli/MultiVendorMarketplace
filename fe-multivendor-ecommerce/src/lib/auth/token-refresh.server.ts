import { gatewayJson, type GatewayContext } from "@/lib/gateway/gateway.server";
import { type TokenPair, tokenPairFrom } from "./session-cookies.server";

export type RefreshResult = { ok: true; pair: TokenPair } | { ok: false; signedOut: boolean };

interface Inflight {
  promise: Promise<RefreshResult>;
  at: number;
}

/**
 * A refresh token works once: presenting it twice makes the backend end the whole session (theft protection).
 * Pages, the proxy file and API calls of several tabs can all find the access token expired at the same moment,
 * so every refresh with the same token shares one call, and its result is reused for a short while.
 * Kept on globalThis so all of this server's modules share it.
 */
const REUSE_MS = 30_000;
const registry = globalThis as typeof globalThis & { __mvmRefresh?: Map<string, Inflight> };
const inflight = (registry.__mvmRefresh ??= new Map<string, Inflight>());

export function refreshSession(refreshToken: string, ctx: Omit<GatewayContext, "accessToken">): Promise<RefreshResult> {
  const now = Date.now();
  for (const [token, entry] of inflight) {
    if (now - entry.at > REUSE_MS) inflight.delete(token);
  }
  const existing = inflight.get(refreshToken);
  if (existing) return existing.promise;
  const promise = gatewayJson<unknown>("/api/v1/auth/refresh", "POST", { refreshToken }, ctx)
    .then(({ status, payload }): RefreshResult => {
      const pair = payload?.status ? tokenPairFrom(payload.data) : null;
      if (pair) return { ok: true, pair };
      // 401 and 400 mean the session is over; anything else (gateway down) may pass, so keep the cookies.
      return { ok: false, signedOut: status === 401 || status === 400 };
    })
    .catch((): RefreshResult => ({ ok: false, signedOut: false }));
  inflight.set(refreshToken, { promise, at: now });
  return promise;
}
