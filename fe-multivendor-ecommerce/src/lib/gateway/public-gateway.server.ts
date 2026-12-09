import { cache } from "react";
import { getSite } from "@/lib/auth/session.server";
import { gatewayJson } from "./gateway.server";

/** A public GET for server-rendered metadata (titles, descriptions); null when missing or unreachable. Once per render. */
export const getPublic = cache(async <T>(path: string): Promise<T | null> => {
  try {
    const { payload } = await gatewayJson<T>(path, "GET", undefined, { site: await getSite() });
    return payload?.status ? payload.data : null;
  } catch {
    return null;
  }
});
