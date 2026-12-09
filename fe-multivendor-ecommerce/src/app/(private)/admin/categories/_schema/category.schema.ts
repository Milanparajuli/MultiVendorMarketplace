import { z } from "zod";
import { percentField } from "@/lib/forms/percent";

export const categoryFormSchema = z.object({
  parentId: z.string(),
  name: z.string().trim().min(1, "Required").max(80).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters"),
  commissionPercent: percentField,
  returnWindowDays: z.string().trim().regex(/^\d{1,2}$/, "0 to 90 days").refine((v) => Number(v) <= 90, "0 to 90 days"),
  active: z.boolean(),
});
export type CategoryForm = z.infer<typeof categoryFormSchema>;

/** Categories nest at most three levels. */
export const MAX_DEPTH = 3;
