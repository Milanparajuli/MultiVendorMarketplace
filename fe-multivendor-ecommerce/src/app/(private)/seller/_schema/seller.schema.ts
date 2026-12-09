import { z } from "zod";
import type { StoreStatus } from "@/components/shared/store-status";
import { emailAddress, phoneNumber, singleLine } from "@/lib/forms/validators";

export type VendorPermission = "MANAGE_PRODUCTS" | "MANAGE_INVENTORY" | "MANAGE_ORDERS" | "VIEW_FINANCE" | "MANAGE_STORE" | "MANAGE_PAYOUTS" | "MANAGE_STAFF";

/** GET /vendors/mine: a store the user belongs to. */
export interface Membership {
  vendorId: string;
  businessName: string;
  displayName: string | null;
  slug: string;
  status: StoreStatus;
  role: "OWNER" | "STAFF";
  permissions: VendorPermission[];
}

export interface PublicStore {
  id: string;
  slug: string;
  displayName: string;
  logoUrl: string | null;
  description: string | null;
  returnPolicy: string | null;
  supportEmail: string | null;
  supportPhone: string | null;
  categories: string[];
  memberSince: string | null;
}

export interface Vendor {
  id: string;
  ownerUserId: string;
  businessName: string;
  slug: string;
  ownerName: string;
  contactEmail: string;
  contactPhone: string;
  businessAddress: string;
  pickupAddress: string;
  registrationNumber: string;
  taxNumber: string | null;
  categories: string[];
  status: StoreStatus;
  statusReason: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
  store: PublicStore | null;
  createdAt: string;
  updatedAt: string;
}

const address = z.string().trim().min(1, "Required").max(500).regex(/^[^\x00-\x08\x0B\x0C\x0E-\x1F\x7F]*$/, "Remove special characters");

export const applicationSchema = z.object({
  businessName: singleLine(150),
  ownerName: singleLine(120),
  contactEmail: emailAddress,
  contactPhone: phoneNumber,
  businessAddress: address,
  pickupAddress: address,
  registrationNumber: singleLine(60),
  taxNumber: singleLine(60, false),
  categories: z.array(z.string()).min(1, "Choose at least one").max(20),
});
export type ApplicationForm = z.infer<typeof applicationSchema>;

/** The application body (PUT) and the nested `application` of POST /vendors. */
export const toApplication = (v: ApplicationForm) => ({ ...v, taxNumber: v.taxNumber || null });
