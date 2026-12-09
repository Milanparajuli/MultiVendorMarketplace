import { type ApiDetail, RequestMethod } from "@/lib/api-request";

const auth = "/auth";

export const authAPI = {
  login: { controllerName: `${auth}/login`, actionName: "AUTH_LOGIN", requestMethod: RequestMethod.POST },
  register: { controllerName: `${auth}/register`, actionName: "AUTH_REGISTER", requestMethod: RequestMethod.POST },
  forgotPassword: { controllerName: `${auth}/password/forgot`, actionName: "AUTH_FORGOT_PASSWORD", requestMethod: RequestMethod.POST },
  resetPassword: { controllerName: `${auth}/password/reset`, actionName: "AUTH_RESET_PASSWORD", requestMethod: RequestMethod.POST },
} satisfies Record<string, ApiDetail>;
