export interface Category {
  id: string;
  parentId: string | null;
  name: string;
  slug: string;
  /** Slugs from the top, e.g. "electronics/phones": orders the tree. */
  path: string;
  depth: number;
  commissionRateBps: number;
  returnWindowDays: number;
  active: boolean;
}

/** A category with its names from the top, e.g. "Electronics › Phones", for showing and choosing. */
export interface LabelledCategory extends Category {
  label: string;
}

export type StoreStatus = "PENDING_REVIEW" | "NEEDS_INFO" | "REJECTED" | "ACTIVE" | "SUSPENDED" | "TERMINATED";

export interface StoreSummary {
  id: string;
  businessName: string;
  slug: string;
  ownerName: string;
  contactEmail: string;
  status: StoreStatus;
  submittedAt: string | null;
  reviewedAt: string | null;
  createdAt: string;
}

export interface CommissionRange {
  minBps: number;
  maxBps: number;
}

/** GET /admin/vendors/{id}: the full record, application details included. */
export interface StoreDetail {
  id: string;
  ownerUserId: string;
  businessName: string;
  slug: string;
  ownerName: string;
  contactEmail: string;
  contactPhone: string;
  businessAddress: string | null;
  pickupAddress: string | null;
  registrationNumber: string | null;
  taxNumber: string | null;
  categories: string[];
  status: StoreStatus;
  statusReason: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
  store: {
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
  } | null;
  createdAt: string;
  updatedAt: string;
}
