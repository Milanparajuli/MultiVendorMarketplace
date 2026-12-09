import { cache } from "react";
import { getSite } from "@/lib/auth/session.server";
import { gatewayJson } from "@/lib/gateway/gateway.server";
import type { CurrentTenant } from "./current-tenant";

/** The marketplace of this request (once per render), or null on the console, the root domain or an unknown host. */
export const getCurrentTenant = cache(async (): Promise<CurrentTenant | null> => {
  const site = await getSite();
  if (site.kind !== "marketplace" && site.kind !== "custom") return null;
  try {
    const { payload } = await gatewayJson<CurrentTenant>("/api/v1/tenant", "GET", undefined, { site });
    return payload?.status ? payload.data : null;
  } catch {
    return null;
  }
});
