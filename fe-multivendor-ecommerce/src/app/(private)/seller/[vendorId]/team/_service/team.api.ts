import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const m = "/vendors/{vendorId}/members";

export const teamAPI = {
  getMembers: { controllerName: m, actionName: "SELLER_MEMBERS", requestMethod: RequestMethod.GET },
  addMember: { controllerName: m, actionName: "SELLER_MEMBER_ADD", requestMethod: RequestMethod.POST },
  setPermissions: { controllerName: `${m}/{memberId}/permissions`, actionName: "SELLER_MEMBER_PERMISSIONS", requestMethod: RequestMethod.PUT },
  removeMember: { controllerName: `${m}/{memberId}`, actionName: "SELLER_MEMBER_REMOVE", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;
