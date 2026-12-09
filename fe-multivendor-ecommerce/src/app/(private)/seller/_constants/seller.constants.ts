import type { VendorPermission } from "../_schema/seller.schema";

export const PERMISSION_LABEL: Record<VendorPermission, { label: string; description: string }> = {
  MANAGE_PRODUCTS: { label: "Products", description: "Create and edit products and prices" },
  MANAGE_INVENTORY: { label: "Stock", description: "Restock, count and record damage" },
  MANAGE_ORDERS: { label: "Orders", description: "Accept, decline and dispatch orders" },
  VIEW_FINANCE: { label: "Finance", description: "See commission and earnings" },
  MANAGE_STORE: { label: "Store profile", description: "Owner only" },
  MANAGE_PAYOUTS: { label: "Payout accounts", description: "Owner only" },
  MANAGE_STAFF: { label: "Team", description: "Owner only" },
};

/** What an owner may give staff; the rest stays with the owner. */
export const GRANTABLE: VendorPermission[] = ["MANAGE_PRODUCTS", "MANAGE_INVENTORY", "MANAGE_ORDERS", "VIEW_FINANCE"];
