import { PLATFORM_SUBDOMAIN, ROOT_DOMAIN, SITE_PROTOCOL } from "@/config/site";

/**
 * Which site a request is for, decided by its host:
 * - `platform`: admin.<root>, the super-admin console (the API calls it X-Tenant "platform");
 * - `marketplace`: <slug>.<root>, one marketplace;
 * - `custom`: any other host, a marketplace on its own verified domain (the gateway recognises it);
 * - `root`: the bare root domain, which only introduces the product.
 */
export type Site =
  | { kind: "platform" }
  | { kind: "marketplace"; slug: string }
  | { kind: "custom"; host: string }
  | { kind: "root" };

const SLUG = /^[a-z0-9](?:[a-z0-9-]{1,38}[a-z0-9])$/;

export function resolveSite(rawHost: string | null | undefined): Site {
  const host = (rawHost ?? "").toLowerCase().trim();
  if (host === "" || host === ROOT_DOMAIN || host === `www.${ROOT_DOMAIN}`) return { kind: "root" };
  const suffix = `.${ROOT_DOMAIN}`;
  if (host.endsWith(suffix)) {
    const sub = host.slice(0, -suffix.length);
    if (sub === PLATFORM_SUBDOMAIN) return { kind: "platform" };
    return SLUG.test(sub) ? { kind: "marketplace", slug: sub } : { kind: "root" };
  }
  return { kind: "custom", host };
}

/** The X-Tenant header value for API calls from this site, if any (custom domains send none). */
export function tenantHeader(site: Site): string | null {
  if (site.kind === "platform") return "platform";
  if (site.kind === "marketplace") return site.slug;
  return null;
}

/** Absolute address of a marketplace's site, e.g. for "Open storefront" links in the platform console. */
export function marketplaceUrl(slug: string, path = "/"): string {
  return `${SITE_PROTOCOL}://${slug}.${ROOT_DOMAIN}${path}`;
}

export function platformUrl(path = "/"): string {
  return `${SITE_PROTOCOL}://${PLATFORM_SUBDOMAIN}.${ROOT_DOMAIN}${path}`;
}

/** "<slug>.<root>", for showing an address without the protocol. */
export function marketplaceHost(slug: string): string {
  return `${slug}.${ROOT_DOMAIN}`;
}
