import { useMutation } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { SessionUser } from "@/lib/auth/session-user";
import type { ForgotPasswordInput, LoginInput, RegisterInput, ResetPasswordInput } from "../_schema/auth.schema";
import { authAPI } from "./auth.api";

/** Sign-in answers carry only the user: this app's server keeps the tokens in httpOnly cookies. */
type SignedIn = { user: SessionUser };

export const useLogin = () =>
  useMutation({
    mutationFn: (body: LoginInput) => apiRequest<SignedIn>({ apiDetails: authAPI.login, body }),
    meta: { disableSuccessToast: true },
  });

export const useRegister = () =>
  useMutation({
    mutationFn: (body: RegisterInput) => apiRequest<SignedIn>({ apiDetails: authAPI.register, body }),
  });

export const useForgotPassword = () =>
  useMutation({
    mutationFn: (body: ForgotPasswordInput) => apiRequest<null>({ apiDetails: authAPI.forgotPassword, body }),
  });

export const useResetPassword = () =>
  useMutation({
    mutationFn: ({ email, code, newPassword }: ResetPasswordInput) =>
      apiRequest<null>({ apiDetails: authAPI.resetPassword, body: { email, code, newPassword } }),
  });
