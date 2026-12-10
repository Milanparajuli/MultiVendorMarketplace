import type { StatusStyle } from "@/components/shared/status-badge";
import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export type ReturnStatus = "REQUESTED" | "CANCELLED" | "APPROVED" | "REJECTED" | "RECEIVED";
export type ReturnReason = "DAMAGED" | "WRONG_ITEM" | "NOT_AS_DESCRIBED" | "MISSING_PARTS" | "CHANGED_MIND" | "OTHER";

/** A return request with the item it is for. `refundAmount`: what was paid for these units. */
export interface ReturnRow {
  id: string;
  customerOrderId: string;
  customerOrderNumber: string;
  vendorOrderId: string;
  vendorOrderNumber: string;
  vendorId: string;
  vendorName: string | null;
  variantId: string;
  productId: string;
  sku: string;
  productTitle: string;
  variantName: string;
  imageUrl: string | null;
  quantity: number;
  refundAmount: number;
  reason: ReturnReason;
  details: string | null;
  status: ReturnStatus;
  decisionNote: string | null;
  resaleable: boolean | null;
  requestedAt: string;
  decidedAt: string | null;
  receivedAt: string | null;
}

export const RETURN_REASON: Record<ReturnReason, string> = {
  DAMAGED: "Arrived damaged",
  WRONG_ITEM: "Wrong item sent",
  NOT_AS_DESCRIBED: "Not as described",
  MISSING_PARTS: "Parts missing",
  CHANGED_MIND: "Changed my mind",
  OTHER: "Something else",
};

export const RETURN_STATUS: Record<ReturnStatus, StatusStyle> = {
  REQUESTED: { label: "Waiting for the store", tone: "warning" },
  APPROVED: { label: "Approved, send it back", tone: "info" },
  RECEIVED: { label: "Received, refund due", tone: "success" },
  REJECTED: { label: "Rejected", tone: "danger" },
  CANCELLED: { label: "Withdrawn", tone: "neutral" },
};

/** Units of this item still free to return: requests not withdrawn or rejected hold theirs. */
export const unitsLeft = (quantity: number, variantId: string, vendorOrderId: string, returns: ReturnRow[]) =>
  quantity -
  returns
    .filter((r) => r.variantId === variantId && r.vendorOrderId === vendorOrderId && r.status !== "CANCELLED" && r.status !== "REJECTED")
    .reduce((n, r) => n + r.quantity, 0);

/** The returns list query prefix: every returns list starts with it, so one invalidation refreshes them all. */
export const RETURNS_KEY = "RETURNS";

export const returnAPI = {
  getMine: { controllerName: "/orders/returns", actionName: "MY_RETURNS", requestMethod: RequestMethod.GET },
  request: { controllerName: "/orders/returns", actionName: "RETURN_REQUEST", requestMethod: RequestMethod.POST },
  cancel: { controllerName: "/orders/returns/{returnId}/cancel", actionName: "RETURN_CANCEL", requestMethod: RequestMethod.POST },
  getForVendor: { controllerName: "/sales/vendors/{vendorId}/returns", actionName: "SELLER_RETURNS", requestMethod: RequestMethod.GET },
  approve: { controllerName: "/sales/vendors/{vendorId}/returns/{returnId}/approve", actionName: "SELLER_RETURN_APPROVE", requestMethod: RequestMethod.POST },
  reject: { controllerName: "/sales/vendors/{vendorId}/returns/{returnId}/reject", actionName: "SELLER_RETURN_REJECT", requestMethod: RequestMethod.POST },
  received: { controllerName: "/sales/vendors/{vendorId}/returns/{returnId}/received", actionName: "SELLER_RETURN_RECEIVED", requestMethod: RequestMethod.POST },
  getAll: { controllerName: "/admin/orders/returns", actionName: "ADMIN_RETURNS", requestMethod: RequestMethod.GET },
} satisfies Record<string, ApiDetail>;
