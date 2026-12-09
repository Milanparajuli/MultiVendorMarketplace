import { z } from "zod";

export type ProductStatus = "DRAFT" | "PENDING_APPROVAL" | "ACTIVE" | "REJECTED" | "HIDDEN" | "REMOVED";

export interface ProductRow {
  id: string;
  slug: string;
  title: string;
  status: ProductStatus;
  minPrice: number;
  maxPrice: number;
  variantCount: number;
  imageUrl: string | null;
  submittedAt: string | null;
  updatedAt: string;
}

export interface Variant {
  id: string;
  sku: string;
  name: string;
  price: number;
  active: boolean;
  inStock: boolean;
  version: number;
}

export interface Product {
  id: string;
  vendorId: string;
  categoryId: string;
  title: string;
  slug: string;
  description: string;
  status: ProductStatus;
  rejectionReason: string | null;
  minPrice: number;
  maxPrice: number;
  images: string[];
  specifications: { name: string; value: string }[];
  variants: Variant[];
  history: { from: ProductStatus | null; to: ProductStatus; reason: string | null; at: string }[];
  submittedAt: string | null;
  publishedAt: string | null;
  version: number;
}

const line = (max: number) => z.string().trim().max(max, `At most ${max} characters`).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");

export const variantSchema = z.object({
  sku: z.string().trim().regex(/^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/, "Letters, digits and . _ -, starting with a letter or digit"),
  name: line(80).min(1, "Name it, e.g. Black / 128 GB"),
  price: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter a price").refine((v) => Number(v) >= 1 && Number(v) <= 10_000_000, "Rs 1 to 1,00,00,000"),
});
export type VariantForm = z.infer<typeof variantSchema>;

export const contentSchema = z.object({
  categoryId: z.string().min(1, "Choose a category"),
  title: line(150).min(3, "At least 3 characters"),
  description: z.string().trim().min(1, "Describe the product").max(5000).regex(/^[^<>\x00-\x09\x0B\x0C\x0E-\x1F\x7F]*$/, "Remove < and > characters"),
  images: z.array(z.object({ url: z.string().trim().max(500).regex(/^https:\/\/[^\s<>"]{4,490}$/, "An https:// image link") })).max(10),
  specifications: z.array(z.object({ name: line(60).min(1, "Required"), value: line(200).min(1, "Required") })).max(30),
});
export type ContentForm = z.infer<typeof contentSchema>;

export const newProductSchema = contentSchema.extend({
  variants: z
    .array(variantSchema)
    .min(1, "Add at least one variant")
    .max(50)
    .refine((vs) => new Set(vs.map((v) => v.sku.toLowerCase())).size === vs.length, "Each SKU must be different"),
});
export type NewProductForm = z.infer<typeof newProductSchema>;

export const toContent = (v: ContentForm) => ({
  categoryId: v.categoryId,
  title: v.title,
  description: v.description,
  images: v.images.map((i) => i.url),
  specifications: v.specifications,
});

export const contentDefaults = (p?: Product): ContentForm => ({
  categoryId: p?.categoryId ?? "",
  title: p?.title ?? "",
  description: p?.description ?? "",
  images: p?.images.map((url) => ({ url })) ?? [],
  specifications: p?.specifications ?? [],
});
