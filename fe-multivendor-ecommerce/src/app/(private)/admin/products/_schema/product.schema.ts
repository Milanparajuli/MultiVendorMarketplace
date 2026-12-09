export type ProductStatus = "DRAFT" | "PENDING_APPROVAL" | "ACTIVE" | "REJECTED" | "HIDDEN" | "REMOVED";

export interface ProductRow {
  id: string;
  vendorId: string;
  slug: string;
  title: string;
  status: ProductStatus;
  minPrice: number | null;
  maxPrice: number | null;
  variantCount: number;
  imageUrl: string | null;
  submittedAt: string | null;
  updatedAt: string;
}

export interface ProductDetail {
  id: string;
  vendorId: string;
  categoryId: string;
  title: string;
  slug: string;
  description: string;
  status: ProductStatus;
  rejectionReason: string | null;
  minPrice: number | null;
  maxPrice: number | null;
  images: string[];
  specifications: { name: string; value: string }[];
  variants: { id: string; sku: string; name: string; price: number; active: boolean; inStock: boolean; version: number }[];
  history: { from: ProductStatus | null; to: ProductStatus; reason: string | null; at: string }[];
  submittedAt: string | null;
  publishedAt: string | null;
  version: number;
}
