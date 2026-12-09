import { z } from "zod";
import { type DurationUnit } from "../../_schema/setting-value";
import { FEATURES, type Plan, QUOTAS, type Quota, SETTINGS, type Setting } from "../../_schema/platform.schema";

const safeText = /^[^<>\p{Cc}]*$/u;

/** The form: limits and rules are typed as text and turned into the request on submit (plan-form.tsx). */
export const planFormSchema = z.object({
  code: z.string().trim().toUpperCase().regex(/^[A-Z][A-Z0-9_]{1,39}$/, "2–40 capital letters, digits and _; start with a letter"),
  name: z.string().trim().min(1, "Required").max(80).regex(safeText, "Remove < and > characters"),
  description: z.string().trim().max(500).regex(safeText, "Remove < and > characters"),
  monthlyPrice: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter an amount, e.g. 2500"),
  active: z.boolean(),
  features: z.array(z.enum(FEATURES)),
  limits: z.record(z.enum(QUOTAS), z.string().trim().regex(/^\d*$/, "A whole number, or empty for unlimited")),
  settings: z.record(z.enum(SETTINGS), z.object({ custom: z.boolean(), amount: z.string(), unit: z.enum(["M", "H", "D"]) })),
});
export type PlanForm = z.infer<typeof planFormSchema>;

export interface PlanRequest {
  code: string;
  name: string;
  description: string | null;
  monthlyPrice: number;
  active: boolean;
  features: Plan["features"];
  limits: Partial<Record<Quota, number>>;
  settings: Partial<Record<Setting, string>>;
}

export type SettingDraftRow = { custom: boolean; amount: string; unit: DurationUnit };
