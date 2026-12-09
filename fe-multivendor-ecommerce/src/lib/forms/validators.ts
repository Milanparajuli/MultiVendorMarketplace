import { z } from "zod";

/** The backend's rules (auth-service StrongPassword, AuthDtos), so a form refuses what the API would refuse. */
export const strongPassword = z
  .string()
  .min(10, "Use at least 10 characters")
  .max(64, "Use at most 64 characters")
  .refine((v) => /\p{L}/u.test(v) && /\p{N}/u.test(v), "Use at least one letter and one number");

export const phoneNumber = z
  .string()
  .trim()
  .regex(/^\+?[1-9][0-9]{6,14}$/, "Enter a valid phone number, e.g. +9779812345678");

export const emailAddress = z.string().trim().min(1, "Enter an email address").max(254).email("Enter a valid email address");

export const personName = z.string().trim().min(1, "Enter a name").max(120, "Use at most 120 characters");

/** The 6-digit codes communication-service emails. */
export const oneTimeCode = z.string().trim().regex(/^[0-9]{6}$/, "Enter the 6-digit code from the email");

/** One line without control characters (the backend's `[^\p{Cntrl}]` fields). */
export const singleLine = (max: number, required = true) => {
  const base = z.string().trim().max(max, `Use at most ${max} characters`).regex(/^[^\p{Cc}]*$/u, "Remove special characters");
  return required ? base.min(1, "Required") : base;
};

/** Text that may span lines but has no other control characters and no < or >. */
export const plainText = (max: number) =>
  z.string().trim().max(max, `Use at most ${max} characters`).regex(/^[^<>\x00-\x08\x0B\x0C\x0E-\x1F\x7F]*$/, "Remove < and > characters");
