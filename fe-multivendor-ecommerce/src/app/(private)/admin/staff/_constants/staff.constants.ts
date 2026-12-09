import type { StatusStyle } from "@/components/shared/status-badge";
import type { Role } from "@/lib/auth/session-user";

export const ROLE_LABEL: Record<Role, string> = {
  CUSTOMER: "Customer",
  VENDOR_OWNER: "Store owner",
  VENDOR_STAFF: "Store team",
  MODERATOR: "Moderator",
  FINANCE: "Finance",
  ADMIN: "Administrator",
  SUPER_ADMIN: "Platform admin",
};

export const ROLE_HELP: Partial<Record<Role, string>> = {
  CUSTOMER: "Shops on the marketplace.",
  MODERATOR: "Reviews stores, products and orders.",
  FINANCE: "Checks payments, refunds and commission.",
  ADMIN: "Everything, including staff and settings.",
};

export const ACCOUNT_STATUS: Record<string, StatusStyle> = {
  ACTIVE: { label: "Active", tone: "success" },
  DISABLED: { label: "Disabled", tone: "danger" },
};
