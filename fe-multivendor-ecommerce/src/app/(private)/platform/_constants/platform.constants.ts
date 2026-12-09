import type { StatusStyle } from "@/components/shared/status-badge";
import type { Feature, Quota, Setting, TenantStatus } from "../_schema/platform.schema";

export const TENANT_STATUS: Record<TenantStatus, StatusStyle> = {
  PROVISIONING: { label: "Setting up", tone: "info" },
  ACTIVE: { label: "Active", tone: "success" },
  OVERDUE: { label: "Overdue", tone: "warning" },
  SUSPENDED: { label: "Suspended", tone: "danger" },
  TERMINATED: { label: "Closed", tone: "neutral" },
};

export const FEATURE_LABEL: Record<Feature, string> = {
  PAYMENTS: "Online payments",
  PAYMENT_ESEWA: "eSewa",
  PAYMENT_KHALTI: "Khalti",
  PAYMENT_FONEPAY: "Fonepay QR",
  PAYMENT_BANK_TRANSFER: "Bank transfer",
  CASH_ON_DELIVERY: "Cash on delivery",
  COUPONS: "Coupons",
  MULTI_VENDOR: "Seller applications",
  VENDOR_STAFF: "Store team members",
  DEVICE_MANAGEMENT: "Device management",
  CUSTOM_DOMAIN: "Custom domain",
};

export const QUOTA_LABEL: Record<Quota, string> = {
  MAX_VENDORS: "Stores",
  MAX_PRODUCTS: "Products",
  ORDERS_PER_MONTH: "Orders a month",
};

export const SETTING_LABEL: Record<Setting, string> = {
  TIME_ZONE: "Time zone",
  ORDER_PAYMENT_WINDOW: "Time to pay for an order",
  ORDER_ACCEPTANCE_WINDOW: "Time for a store to accept",
  ORDER_RESERVATION_GRACE: "Stock reservation grace",
  ORDER_VERIFICATION_WINDOW: "Time to verify an order",
  ORDER_DELIVERY_CHARGE: "Delivery charge",
  PAYMENT_REVIEW_AFTER: "Review pending payments after",
  COMMISSION_MIN_BPS: "Lowest commission",
  COMMISSION_MAX_BPS: "Highest commission",
};
