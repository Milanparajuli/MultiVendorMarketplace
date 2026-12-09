import { z } from "zod";
import { percentField } from "@/lib/forms/percent";

export interface Coupon {
  id: string;
  code: string;
  description: string | null;
  discountType: "FIXED" | "PERCENT";
  /** FIXED: rupees off; PERCENT: basis points (1000 = 10%). */
  discountValue: number;
  maxDiscount: number | null;
  minOrderValue: number | null;
  startsAt: string;
  endsAt: string;
  usageLimit: number | null;
  perCustomerLimit: number | null;
  usedCount: number;
  fundedBy: string;
  active: boolean;
}

const whole = (msg: string) => z.string().trim().regex(/^\d*$/, msg);

export const couponFormSchema = z
  .object({
    code: z.string().trim().regex(/^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$/, "3–30 letters, digits, - or _"),
    description: z.string().trim().max(200).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
    discountType: z.enum(["FIXED", "PERCENT"]),
    amount: z.string().trim(),
    maxDiscount: whole("Whole rupees"),
    minOrderValue: whole("Whole rupees"),
    startsAt: z.string().min(1, "Choose when it starts"),
    endsAt: z.string().min(1, "Choose when it ends"),
    usageLimit: whole("A whole number, or empty for no limit"),
    perCustomerLimit: whole("1 to 100").refine((v) => !v || (Number(v) >= 1 && Number(v) <= 100), "1 to 100"),
    active: z.boolean(),
  })
  .superRefine((v, ctx) => {
    if (v.discountType === "PERCENT" ? !percentField.safeParse(v.amount).success || Number(v.amount) <= 0 || Number(v.amount) > 100 : !/^[1-9]\d{0,6}$/.test(v.amount)) {
      ctx.addIssue({ code: "custom", path: ["amount"], message: v.discountType === "PERCENT" ? "A percentage above 0, up to 100" : "Whole rupees, at least 1" });
    }
    if (v.startsAt && v.endsAt && new Date(v.endsAt) <= new Date(v.startsAt)) ctx.addIssue({ code: "custom", path: ["endsAt"], message: "End after the start" });
  });
export type CouponForm = z.infer<typeof couponFormSchema>;
