import type { SelectOption } from "@/components/shared/form/form-select-field";
import { TENANT_STATUS } from "../../_constants/platform.constants";

export const STATUS_FILTER_OPTIONS: SelectOption[] = [
  { value: "ALL", label: "All statuses" },
  ...Object.entries(TENANT_STATUS).map(([value, style]) => ({ value, label: style.label })),
];

/** Services a marketplace needs before it opens; shown as set-up progress. */
export const SERVICE_LABEL: Record<string, string> = {
  "auth-service": "Accounts",
  "catalog-service": "Catalogue",
  "vendor-service": "Stores",
  "inventory-service": "Inventory",
  "order-service": "Orders",
  "payment-service": "Payments",
  "device-service": "Devices",
  "communication-service": "Email and notifications",
  "scheduler-service": "Background jobs",
};
