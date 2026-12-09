import { z } from "zod";

export interface AdminOrderRow {
  id: string;
  orderNumber: string;
  customerId: string;
  status: string;
  paymentStatus: string;
  paymentMethod: string;
  totalPayable: number;
  verifiedPaid: number;
  refunded: number;
  storeCount: number;
  placedAt: string;
  paymentDueAt: string | null;
}

export interface AdminOrderListParams {
  status?: string;
  paymentStatus?: string;
  orderNumber?: string;
  page: number;
  size: number;
}

const text = z.string().trim().max(500).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");

/** One delivery attempt (order-service DeliveryRequest): proof when delivered, cause and cost when failed. */
export const deliverySchema = z
  .object({
    outcome: z.enum(["DELIVERED", "FAILED"]),
    proofType: z.string(),
    proofReference: z.string().trim().max(200).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
    failureReason: z.string(),
    costBorneBy: z.string(),
    notes: text,
  })
  .superRefine((v, ctx) => {
    if (v.outcome === "DELIVERED") {
      if (!v.proofType) ctx.addIssue({ code: "custom", path: ["proofType"], message: "Choose the proof" });
      if (!v.proofReference) ctx.addIssue({ code: "custom", path: ["proofReference"], message: "Enter the reference, e.g. the consignment number" });
    } else {
      if (!v.failureReason) ctx.addIssue({ code: "custom", path: ["failureReason"], message: "Choose what went wrong" });
      if (!v.costBorneBy) ctx.addIssue({ code: "custom", path: ["costBorneBy"], message: "Choose who bears the cost" });
    }
  });
export type DeliveryForm = z.infer<typeof deliverySchema>;
