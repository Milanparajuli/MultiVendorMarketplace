export type { ProductCard } from "@/lib/catalog/product-card";

export interface PublicProduct {
  id: string;
  slug: string;
  title: string;
  description: string;
  minPrice: number;
  maxPrice: number;
  inStock: boolean;
  vendor: { id: string; slug: string; name: string };
  category: { id: string; name: string; path: string };
  images: string[];
  specifications: { name: string; value: string }[];
  variants: { id: string; sku: string; name: string; price: number; inStock: boolean }[];
  ratingCount: number;
  ratingAverage: number | null;
  /** False for a single item without variants: the product's own id is what goes in the cart. */
  hasVariants: boolean;
  sku: string | null;
}

export interface StoreCard {
  id: string;
  slug: string;
  displayName: string;
  logoUrl: string | null;
  description: string | null;
  categories: string[];
}

export interface PublicStorePage extends StoreCard {
  returnPolicy: string | null;
  supportEmail: string | null;
  supportPhone: string | null;
  memberSince: string | null;
}

export type ProductSort = "newest" | "price_asc" | "price_desc";

export interface ProductFilters {
  q?: string;
  categoryId?: string;
  vendorId?: string;
  minPrice?: number;
  maxPrice?: number;
  inStock?: boolean;
  sort?: ProductSort;
}
