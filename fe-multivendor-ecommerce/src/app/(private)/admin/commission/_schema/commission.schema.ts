import { z } from "zod";
import { percentField } from "@/lib/forms/percent";

export type RuleScope = "STORE_CATEGORY" | "STORE" | "CATEGORY" | "MARKETPLACE";
export type RuleState = "ACTIVE" | "UPCOMING" | "ENDED";

export interface CommissionRule {
  id: string;
  scope: RuleScope;
  vendorId: string | null;
  vendorName: string | null;
  categoryId: string | null;
  categoryPath: string | null;
  rateBps: number;
  startsAt: string;
  endsAt: string | null;
  state: RuleState;
  note: string | null;
  createdAt: string;
}

const future = (v: string | undefined) => !v || new Date(v).getTime() > Date.now() - 60_000;

export const ruleFormSchema = z
  .object({
    scope: z.enum(["MARKETPLACE", "STORE", "CATEGORY", "STORE_CATEGORY"]),
    vendorId: z.string().optional(),
    categoryId: z.string().optional(),
    ratePercent: percentField,
    startsAt: z.string().optional().refine(future, "Pick now or a later time"),
    endsAt: z.string().optional().refine(future, "Pick a later time"),
    note: z.string().trim().max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
  })
  .superRefine((v, ctx) => {
    if ((v.scope === "STORE" || v.scope === "STORE_CATEGORY") && !v.vendorId) ctx.addIssue({ code: "custom", path: ["vendorId"], message: "Choose a store" });
    if ((v.scope === "CATEGORY" || v.scope === "STORE_CATEGORY") && !v.categoryId) ctx.addIssue({ code: "custom", path: ["categoryId"], message: "Choose a category" });
    if (v.startsAt && v.endsAt && new Date(v.endsAt) <= new Date(v.startsAt)) ctx.addIssue({ code: "custom", path: ["endsAt"], message: "End after the start" });
  });
export type RuleForm = z.infer<typeof ruleFormSchema>;
