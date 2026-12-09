import { useMutation, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Plan } from "../../_schema/platform.schema";
import { platformAPI } from "../../_service/platform.api";
import type { PlanRequest } from "../_schema/plan.schema";
import { planAPI } from "./plan.api";

/** Creates when planId is absent, else updates; either way the plan list (shared by the console) is refreshed. */
export const useSavePlan = (planId?: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: PlanRequest) =>
      planId
        ? apiRequest<Plan>({ apiDetails: planAPI.updatePlan, pathParams: { planId }, body })
        : apiRequest<Plan>({ apiDetails: planAPI.createPlan, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [platformAPI.getPlans.actionName] }),
  });
};
