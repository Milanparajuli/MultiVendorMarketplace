import { privateRoutePath, publicRoutePath } from "@/router";

export const HEADER_NAV = [
  { path: publicRoutePath.products, labelKey: "products" },
  { path: publicRoutePath.category, labelKey: "categories" },
] as const;

export const ACCOUNT_NAV = [
  { sectionTitleKey: "account", items: [{ path: privateRoutePath.account, labelKey: "overview" }] },
] as const;
