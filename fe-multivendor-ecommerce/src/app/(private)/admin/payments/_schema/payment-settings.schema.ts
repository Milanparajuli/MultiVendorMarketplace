import { z } from "zod";

const safe = (max: number) => z.string().trim().max(max).regex(/^[^<>]*$/, "Remove < and > characters");

export const providerFormSchema = z
  .object({
    provider: z.enum(["ESEWA", "KHALTI"]),
    environment: z.enum(["TEST", "LIVE"]),
    merchantCode: z.string().trim().max(64).regex(/^[A-Za-z0-9_-]*$/, "Letters, digits, - and _"),
    secretKey: z.string().min(8, "At least 8 characters").max(200).regex(/^\S+$/, "No spaces"),
  })
  .refine((v) => v.provider !== "ESEWA" || v.merchantCode.length > 0, { path: ["merchantCode"], message: "eSewa needs the product code" });
export type ProviderForm = z.infer<typeof providerFormSchema>;

export const instructionsFormSchema = z
  .object({
    method: z.enum(["BANK_TRANSFER", "QR", "CASH_ON_DELIVERY"]),
    accountName: safe(100).min(1, "Required"),
    bankName: safe(100),
    accountNumber: z.string().trim().max(40).regex(/^[0-9A-Za-z -]*$/, "Letters, digits, spaces and -"),
    branch: safe(100),
    qrImageUrl: z.string().trim().max(500).regex(/^(https:\/\/[^\s<>"]{4,490})?$/, "An https:// link to the QR image"),
    note: safe(500),
  })
  .superRefine((v, ctx) => {
    if (v.method === "BANK_TRANSFER") {
      if (!v.bankName) ctx.addIssue({ code: "custom", path: ["bankName"], message: "Required for bank transfers" });
      if (!v.accountNumber) ctx.addIssue({ code: "custom", path: ["accountNumber"], message: "Required for bank transfers" });
    }
    if (v.method === "QR" && !v.qrImageUrl) ctx.addIssue({ code: "custom", path: ["qrImageUrl"], message: "Required for QR payments" });
  });
export type InstructionsForm = z.infer<typeof instructionsFormSchema>;
