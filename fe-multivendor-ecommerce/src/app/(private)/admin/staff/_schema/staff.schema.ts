import { z } from "zod";
import type { Role } from "@/lib/auth/session-user";
import { emailAddress, personName, strongPassword } from "@/lib/forms/validators";

export interface Account {
  id: string;
  email: string;
  phone: string | null;
  fullName: string;
  status: "ACTIVE" | "DISABLED";
  roles: Role[];
  lastLoginAt: string | null;
  createdAt: string;
  emailVerified: boolean;
}

export interface AccountDevice {
  id: string;
  deviceId: string;
  name: string | null;
  platform: string | null;
  appVersion: string | null;
  userAgent: string | null;
  lastIp: string | null;
  firstSeenAt: string;
  lastSeenAt: string;
  lastSignInAt: string | null;
  signedOutAt: string | null;
  signedIn: boolean;
  pushEnabled: boolean;
}

/** The roles an administrator may give (auth-service UserService.ADMIN_ASSIGNABLE); store roles come from onboarding. */
export const ASSIGNABLE_ROLES = ["CUSTOMER", "MODERATOR", "FINANCE", "ADMIN"] as const satisfies readonly Role[];
export type AssignableRole = (typeof ASSIGNABLE_ROLES)[number];

const roles = z.array(z.enum(ASSIGNABLE_ROLES)).min(1, "Choose at least one role");
const reason = z.string().trim().min(5, "Give a reason of at least 5 characters").max(500);

export const createAccountSchema = z.object({
  fullName: personName,
  email: emailAddress,
  phone: z.string().trim().regex(/^(\+?[1-9][0-9]{6,14})?$/, "Enter a valid phone number, e.g. +9779812345678"),
  password: strongPassword,
  roles,
});
export type CreateAccountInput = z.infer<typeof createAccountSchema>;

export const rolesChangeSchema = z.object({ roles, reason });
export type RolesChangeInput = z.infer<typeof rolesChangeSchema>;

export const statusChangeSchema = z.object({ reason });
export type StatusChangeInput = z.infer<typeof statusChangeSchema>;

export interface AccountListParams {
  q?: string;
  role?: Role;
  status?: Account["status"];
  page: number;
  size: number;
}
