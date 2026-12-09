import { z } from "zod";

export interface StockItem {
  variantId: string;
  productId: string;
  sku: string;
  physical: number;
  reserved: number;
  available: number;
  damaged: number;
  lowStockThreshold: number;
  lowStock: boolean;
  updatedAt: string;
}

export interface Movement {
  id: string;
  movementType: string;
  physicalDelta: number;
  reservedDelta: number;
  damagedDelta: number;
  physicalAfter: number;
  reservedAfter: number;
  damagedAfter: number;
  reason: string | null;
  reference: string | null;
  actor: string | null;
  createdAt: string;
  warehouseName: string | null;
  toWarehouseName: string | null;
}

/** Units of one variant in one warehouse. */
export interface Holding {
  warehouseId: string;
  name: string;
  code: string;
  main: boolean;
  active: boolean;
  physical: number;
  damaged: number;
}

export const transferSchema = z
  .object({
    fromWarehouseId: z.string().min(1, "Choose where the units are"),
    toWarehouseId: z.string().min(1, "Choose where they go"),
    quantity: z.string().trim().regex(/^\d{1,6}$/, "A whole number").refine((v) => Number(v) >= 1, "At least 1"),
    reason: z.string().trim().max(500).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
  })
  .refine((v) => v.fromWarehouseId !== v.toWarehouseId, { path: ["toWarehouseId"], message: "Choose a different warehouse" });
export type TransferForm = z.infer<typeof transferSchema>;

export type ManualMovement = "RESTOCK" | "DAMAGE" | "ADJUSTMENT" | "COUNT";

export const movementSchema = z
  .object({
    type: z.enum(["RESTOCK", "DAMAGE", "ADJUSTMENT", "COUNT"]),
    quantity: z.string().trim().regex(/^-?\d{1,6}$/, "A whole number"),
    reason: z.string().trim().max(500).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
    warehouseId: z.string(),
  })
  .superRefine((v, ctx) => {
    const n = Number(v.quantity);
    const fail = (message: string) => ctx.addIssue({ code: "custom", path: ["quantity"], message });
    if (Math.abs(n) > 100_000) fail("At most 100,000");
    else if ((v.type === "RESTOCK" || v.type === "DAMAGE") && n <= 0) fail("How many units, at least 1");
    else if (v.type === "COUNT" && n < 0) fail("The counted total, 0 or more");
    else if (v.type === "ADJUSTMENT" && n === 0) fail("A change, e.g. 5 or -3");
    if (v.type !== "RESTOCK" && !v.reason) ctx.addIssue({ code: "custom", path: ["reason"], message: "Say why, for the stock history" });
  });
export type MovementForm = z.infer<typeof movementSchema>;
