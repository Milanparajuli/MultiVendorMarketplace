import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const p = "/admin/payments";

export const paymentAPI = {
  getPayments: { controllerName: p, actionName: "ADMIN_PAYMENTS", requestMethod: RequestMethod.GET },
  getPayment: { controllerName: `${p}/{paymentId}`, actionName: "ADMIN_PAYMENT", requestMethod: RequestMethod.GET },
  recheck: { controllerName: `${p}/{paymentId}/recheck`, actionName: "ADMIN_PAYMENT_RECHECK", requestMethod: RequestMethod.POST },
  reviewed: { controllerName: `${p}/{paymentId}/reviewed`, actionName: "ADMIN_PAYMENT_REVIEWED", requestMethod: RequestMethod.POST },
  getManual: { controllerName: `${p}/manual`, actionName: "ADMIN_MANUAL_PAYMENTS", requestMethod: RequestMethod.GET },
  recordManual: { controllerName: `${p}/manual`, actionName: "ADMIN_MANUAL_RECORD", requestMethod: RequestMethod.POST },
  verifyManual: { controllerName: `${p}/manual/{id}/verify`, actionName: "ADMIN_MANUAL_VERIFY", requestMethod: RequestMethod.POST },
  rejectManual: { controllerName: `${p}/manual/{id}/reject`, actionName: "ADMIN_MANUAL_REJECT", requestMethod: RequestMethod.POST },
  getRefunds: { controllerName: `${p}/refunds`, actionName: "ADMIN_REFUNDS", requestMethod: RequestMethod.GET },
  requestRefund: { controllerName: `${p}/refunds`, actionName: "ADMIN_REFUND_REQUEST", requestMethod: RequestMethod.POST },
  approveRefund: { controllerName: `${p}/refunds/{refundId}/approve`, actionName: "ADMIN_REFUND_APPROVE", requestMethod: RequestMethod.POST },
  rejectRefund: { controllerName: `${p}/refunds/{refundId}/reject`, actionName: "ADMIN_REFUND_REJECT", requestMethod: RequestMethod.POST },
  getProviders: { controllerName: `${p}/providers`, actionName: "ADMIN_PROVIDERS", requestMethod: RequestMethod.GET },
  saveProvider: { controllerName: `${p}/providers/{provider}`, actionName: "ADMIN_PROVIDER_SAVE", requestMethod: RequestMethod.PUT },
  removeProvider: { controllerName: `${p}/providers/{provider}`, actionName: "ADMIN_PROVIDER_REMOVE", requestMethod: RequestMethod.DELETE },
  getInstructions: { controllerName: `${p}/instructions`, actionName: "ADMIN_INSTRUCTIONS", requestMethod: RequestMethod.GET },
  saveInstructions: { controllerName: `${p}/instructions/{method}`, actionName: "ADMIN_INSTRUCTIONS_SAVE", requestMethod: RequestMethod.PUT },
  removeInstructions: { controllerName: `${p}/instructions/{method}`, actionName: "ADMIN_INSTRUCTIONS_REMOVE", requestMethod: RequestMethod.DELETE },
} satisfies Record<string, ApiDetail>;
