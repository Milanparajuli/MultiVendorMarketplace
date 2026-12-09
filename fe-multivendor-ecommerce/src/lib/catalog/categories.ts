import { type ApiDetail, RequestMethod } from "@/lib/api-request";

/** GET /categories: active categories, flat and ordered by path. */
export interface PublicCategory {
  id: string;
  parentId: string | null;
  name: string;
  slug: string;
  path: string;
  depth: number;
  returnWindowDays: number;
}

/** Adds "Parent › Child" labels and sorts by the tree. */
export function labelCategories<T extends { id: string; parentId: string | null; name: string; path: string }>(categories: T[]): (T & { label: string })[] {
  const byId = new Map(categories.map((c) => [c.id, c]));
  const label = (c: T): string => {
    const parent = c.parentId ? byId.get(c.parentId) : undefined;
    return parent ? `${label(parent)} › ${c.name}` : c.name;
  };
  return [...categories].sort((a, b) => a.path.localeCompare(b.path)).map((c) => ({ ...c, label: label(c) }));
}

/** A top-level category as the code a store application lists, e.g. "home-decor" → "HOME_DECOR". */
export const categoryCode = (slug: string) => slug.toUpperCase().replace(/[^A-Z0-9]+/g, "_").replace(/^_+|_+$/g, "").slice(0, 60);

export const publicCategoryAPI = {
  getCategories: { controllerName: "/categories", actionName: "PUBLIC_CATEGORIES", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
