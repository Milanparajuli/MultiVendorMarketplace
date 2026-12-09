import { z } from "zod";

export const roleSchema = z.enum(["CUSTOMER", "VENDOR_OWNER", "VENDOR_STAFF", "MODERATOR", "FINANCE", "ADMIN", "SUPER_ADMIN"]);
export type Role = z.infer<typeof roleSchema>;

/** GET /users/me: the signed-in account. */
export const sessionUserSchema = z.object({
  id: z.string(),
  email: z.string(),
  phone: z.string().nullable(),
  fullName: z.string(),
  status: z.string(),
  roles: z.array(roleSchema),
  lastLoginAt: z.string().nullable(),
  createdAt: z.string(),
  emailVerified: z.boolean(),
});
export type SessionUser = z.infer<typeof sessionUserSchema>;

export function hasAnyRole(user: SessionUser | null | undefined, ...roles: Role[]): boolean {
  return user !== null && user !== undefined && roles.some((role) => user.roles.includes(role));
}

/** Marketplace staff (anyone who uses /admin). */
export const STAFF_ROLES: readonly Role[] = ["ADMIN", "MODERATOR", "FINANCE"];
