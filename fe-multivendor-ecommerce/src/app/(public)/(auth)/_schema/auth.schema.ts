import { z } from "zod";
import { emailAddress, oneTimeCode, personName, phoneNumber, strongPassword } from "@/lib/forms/validators";

export const loginSchema = z.object({
  email: emailAddress,
  password: z.string().min(1, "Enter your password").max(128),
});
export type LoginInput = z.infer<typeof loginSchema>;

export const registerSchema = z.object({
  fullName: personName,
  email: emailAddress,
  phone: phoneNumber,
  password: strongPassword,
});
export type RegisterInput = z.infer<typeof registerSchema>;

export const forgotPasswordSchema = z.object({ email: emailAddress });
export type ForgotPasswordInput = z.infer<typeof forgotPasswordSchema>;

export const resetPasswordSchema = z
  .object({ email: emailAddress, code: oneTimeCode, newPassword: strongPassword, confirmPassword: z.string() })
  .refine((v) => v.newPassword === v.confirmPassword, { path: ["confirmPassword"], message: "The passwords do not match" });
export type ResetPasswordInput = z.infer<typeof resetPasswordSchema>;
