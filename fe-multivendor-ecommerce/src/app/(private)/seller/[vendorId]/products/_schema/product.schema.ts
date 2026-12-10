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
  hasVariants: boolean;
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
  /** False for a simple product: one item with its own SKU and price, and no variants. */
  hasVariants: boolean;
  sku: string | null;
  price: number | null;
}

const line = (max: number) => z.string().trim().max(max, `At most ${max} characters`).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");

const SKU = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/;
const SKU_HINT = "Letters, digits and . _ -, starting with a letter or digit";
const PRICE = /^\d+(\.\d{1,2})?$/;
const priceOk = (v: string) => PRICE.test(v) && Number(v) >= 1 && Number(v) <= 10_000_000;
const PRICE_HINT = "Enter a price from Rs 1 to 1,00,00,000";
export const priceSchema = z.string().trim().refine(priceOk, PRICE_HINT);

export const variantSchema = z.object({
  sku: z.string().trim().regex(SKU, SKU_HINT),
  name: line(80).min(1, "Name it, e.g. Black / 128 GB"),
  price: priceSchema,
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

/** Sold in variants, or as one simple item with its own SKU and price (e.g. a single book). Fixed once created. */
export const newProductSchema = contentSchema
  .extend({
    kind: z.enum(["variants", "simple"]),
    variants: z.array(variantSchema).max(50),
    simple: z.object({ sku: z.string().trim(), price: z.string().trim() }),
  })
  .superRefine((v, ctx) => {
    if (v.kind === "variants") {
      if (v.variants.length === 0) ctx.addIssue({ code: "custom", path: ["variants"], message: "Add at least one variant" });
      else if (new Set(v.variants.map((x) => x.sku.toLowerCase())).size !== v.variants.length)
        ctx.addIssue({ code: "custom", path: ["variants"], message: "Each SKU must be different" });
      return;
    }
    if (!SKU.test(v.simple.sku)) ctx.addIssue({ code: "custom", path: ["simple", "sku"], message: SKU_HINT });
    if (!priceOk(v.simple.price)) ctx.addIssue({ code: "custom", path: ["simple", "price"], message: PRICE_HINT });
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
