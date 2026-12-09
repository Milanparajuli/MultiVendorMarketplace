import { type ApiDetail, RequestMethod } from "@/lib/api-request";

export const termAPI = {
  getTerms: { controllerName: "/admin/catalog/prohibited-terms", actionName: "ADMIN_TERMS", requestMethod: RequestMethod.GET },
  addTerm: { controllerName: "/admin/catalog/prohibited-terms", actionName: "ADMIN_TERM_ADD", requestMethod: RequestMethod.POST },
  removeTerm: { controllerName: "/admin/catalog/prohibited-terms/{termId}", actionName: "ADMIN_TERM_REMOVE", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;

export interface ProhibitedTerm {
  id: string;
  term: string;
  createdAt: string;
}
