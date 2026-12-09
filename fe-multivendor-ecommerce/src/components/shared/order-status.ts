import type { StatusStyle } from "./status-badge";

/** Order and payment states, shared by the admin, seller and customer order pages. */
export const ORDER_STATUS: Record<string, StatusStyle> = {
  PLACED: { label: "Placed", tone: "info" },
  CONFIRMED: { label: "Confirmed", tone: "info" },
  PARTIALLY_DISPATCHED: { label: "Partly shipped", tone: "info" },
  DISPATCHED: { label: "Shipped", tone: "info" },
  PARTIALLY_DELIVERED: { label: "Partly delivered", tone: "success" },
  DELIVERED: { label: "Delivered", tone: "success" },
  PARTIALLY_CANCELLED: { label: "Partly cancelled", tone: "warning" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
};

export const PAYMENT_STATUS: Record<string, StatusStyle> = {
  UNPAID: { label: "Unpaid", tone: "warning" },
  PARTIALLY_PAID: { label: "Partly paid", tone: "warning" },
  PAID: { label: "Paid", tone: "success" },
  OVERPAID: { label: "Overpaid", tone: "info" },
  PARTIALLY_REFUNDED: { label: "Partly refunded", tone: "neutral" },
  REFUNDED: { label: "Refunded", tone: "neutral" },
};
