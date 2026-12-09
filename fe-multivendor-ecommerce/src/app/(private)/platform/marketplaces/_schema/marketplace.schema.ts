import { z } from "zod";
import { emailAddress, personName, strongPassword } from "@/lib/forms/validators";
import type { Feature, Quota, Setting, TenantStatus } from "../../_schema/platform.schema";

// ---- responses ----

export interface TenantRow {
  id: string;
  slug: string;
  name: string;
  contactEmail: string;
  status: TenantStatus;
  planCode: string;
  planName: string;
  monthlyPrice: number;
  createdAt: string;
  activatedAt: string | null;
}

export interface TenantOverride {
  kind: "FEATURE" | "LIMIT" | "SETTING";
  name: string;
  value: string | null;
  expiresAt: string | null;
  reason: string;
  setBy: string;
  setAt: string;
}

export interface Tenant {
  id: string;
  slug: string;
  name: string;
  legalName: string;
  contactEmail: string;
  contactPhone: string;
  status: TenantStatus;
  statusReason: string | null;
  createdAt: string;
  activatedAt: string | null;
  plan: { id: string; code: string; name: string };
  entitlements: { version: number; features: Feature[]; limits: Partial<Record<Quota, number>>; settings: Record<Setting, string> };
  overrides: TenantOverride[];
  readyServices: string[];
  pendingServices: string[];
  domains: { host: string; verificationToken: string; verifiedAt: string | null }[];
}

export interface TenantListParams {
  status?: TenantStatus;
  planCode?: string;
  q?: string;
  page: number;
  size: number;
}

// ---- requests (rules mirror tenant-service's TenantDtos) ----

const safeText = (max: number) =>
  z.string().trim().min(1, "Required").max(max, `Use at most ${max} characters`).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");
const tenantPhone = z.string().trim().regex(/^\+?[0-9]{7,15}$/, "Enter a valid phone number, e.g. +9779812345678");
export const reasonField = z.string().trim().min(5, "Give a reason of at least 5 characters").max(300).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");

export const profileSchema = z.object({
  name: safeText(120),
  legalName: safeText(200),
  contactEmail: emailAddress,
  contactPhone: tenantPhone,
});
export type ProfileInput = z.infer<typeof profileSchema>;

export const createTenantSchema = z.object({
  slug: z
    .string()
    .trim()
    .toLowerCase()
    .regex(/^[a-z][a-z0-9-]{1,38}[a-z0-9]$/, "3–40 lowercase letters, digits and hyphens; start with a letter, end with a letter or digit"),
  planCode: z.string().min(1, "Choose a plan"),
  profile: profileSchema,
  admin: z.object({ fullName: personName, email: emailAddress, phone: tenantPhone, password: strongPassword }),
});
export type CreateTenantInput = z.infer<typeof createTenantSchema>;

export const statusChangeSchema = z.object({ reason: reasonField });
export type StatusChangeInput = z.infer<typeof statusChangeSchema>;

export const changePlanSchema = z.object({ planCode: z.string().min(1, "Choose a plan"), reason: reasonField });
export type ChangePlanInput = z.infer<typeof changePlanSchema>;

export const domainSchema = z.object({
  host: z
    .string()
    .trim()
    .toLowerCase()
    .regex(/^(?=.{4,253}$)[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$/, "Enter a domain such as shop.example.com"),
});
export type DomainInput = z.infer<typeof domainSchema>;

/** Overrides: optional expiry from a datetime-local input, sent as an ISO instant. */
export const expiryField = z
  .string()
  .optional()
  .refine((v) => !v || new Date(v).getTime() > Date.now(), "Pick a time in the future");
