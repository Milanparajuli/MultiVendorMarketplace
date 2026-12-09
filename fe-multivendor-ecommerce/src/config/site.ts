export const siteConfig = {
  name: "Marketplace Cloud",
  description: "Run your own multi-vendor marketplace: stores, products, orders and payments in one place.",
  platformName: "Platform console",
} as const;

/** The domain every site hangs off, e.g. "localhost:3000" or "example.com". */
export const ROOT_DOMAIN = (process.env.NEXT_PUBLIC_ROOT_DOMAIN ?? "localhost:3000").toLowerCase();
export const SITE_PROTOCOL = process.env.NEXT_PUBLIC_SITE_PROTOCOL === "https" ? "https" : "http";

/** The sub-domain of the platform console; also the slug the backend reserves, so no marketplace can take it. */
export const PLATFORM_SUBDOMAIN = "admin";
