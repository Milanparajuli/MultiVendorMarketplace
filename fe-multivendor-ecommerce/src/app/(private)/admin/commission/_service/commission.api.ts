import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const commissionAPI = {
  getRules: { controllerName: "/admin/catalog/commission-rules", actionName: "ADMIN_COMMISSION_RULES", requestMethod: RequestMethod.GET },
  createRule: { controllerName: "/admin/catalog/commission-rules", actionName: "ADMIN_COMMISSION_RULE_CREATE", requestMethod: RequestMethod.POST },
  endRule: { controllerName: "/admin/catalog/commission-rules/{ruleId}/end", actionName: "ADMIN_COMMISSION_RULE_END", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
