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

/** One store's part of an order. */
export const VENDOR_ORDER_STATUS: Record<string, StatusStyle> = {
  AWAITING_ACCEPTANCE: { label: "Waiting for the store", tone: "warning" },
  ACCEPTED: { label: "Being packed", tone: "info" },
  DISPATCHED: { label: "On the way", tone: "info" },
  DELIVERY_FAILED: { label: "Delivery failed", tone: "danger" },
  DELIVERED: { label: "Delivered", tone: "success" },
  REJECTED: { label: "Declined by store", tone: "neutral" },
  CANCELLED: { label: "Cancelled", tone: "neutral" },
};

export const PAYMENT_METHOD_LABEL: Record<string, string> = {
  CASH_ON_DELIVERY: "Cash on delivery",
  ESEWA: "eSewa",
  KHALTI: "Khalti",
  FONEPAY: "Fonepay QR",
  BANK_TRANSFER: "Bank transfer",
  QR: "QR payment",
};
