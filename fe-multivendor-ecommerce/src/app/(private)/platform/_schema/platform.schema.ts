/** Contracts of tenant-service's platform API (docs/frontend/api-reference.md, "platform"). */

export const FEATURES = [
  "PAYMENTS", "PAYMENT_ESEWA", "PAYMENT_KHALTI", "PAYMENT_FONEPAY", "PAYMENT_BANK_TRANSFER", "CASH_ON_DELIVERY",
  "COUPONS", "MULTI_VENDOR", "VENDOR_STAFF", "DEVICE_MANAGEMENT", "CUSTOM_DOMAIN",
] as const;
export type Feature = (typeof FEATURES)[number];

export const QUOTAS = ["MAX_VENDORS", "MAX_PRODUCTS", "ORDERS_PER_MONTH"] as const;
export type Quota = (typeof QUOTAS)[number];

export const SETTINGS = [
  "TIME_ZONE", "ORDER_PAYMENT_WINDOW", "ORDER_ACCEPTANCE_WINDOW", "ORDER_RESERVATION_GRACE", "ORDER_VERIFICATION_WINDOW",
  "ORDER_DELIVERY_CHARGE", "PAYMENT_REVIEW_AFTER", "COMMISSION_MIN_BPS", "COMMISSION_MAX_BPS",
] as const;
export type Setting = (typeof SETTINGS)[number];
export type SettingType = "DURATION" | "MONEY" | "INTEGER" | "ZONE";

export interface Catalogue {
  features: { feature: Feature; requires: Feature | null; description: string }[];
  quotas: { quota: Quota; monthly: boolean; description: string }[];
  settings: { setting: Setting; type: SettingType; defaultValue: string; min: string | null; max: string | null; description: string }[];
}

export interface Plan {
  id: string;
  code: string;
  name: string;
  description: string | null;
  monthlyPrice: number;
  active: boolean;
  features: Feature[];
  /** A quota absent here is unlimited. */
  limits: Partial<Record<Quota, number>>;
  settings: Partial<Record<Setting, string>>;
  tenantCount: number;
}

export type TenantStatus = "PROVISIONING" | "ACTIVE" | "OVERDUE" | "SUSPENDED" | "TERMINATED";

export interface PlatformJob {
  key: string;
  service: string;
  description: string;
  defaultSchedule: string;
  minEvery: string;
  timeout: string;
  maxItems: number;
  pausedEverywhere: boolean;
  pauseReason: string | null;
  /** Marketplaces where this job failed several times in a row. */
  marketplacesFailing: number;
}
