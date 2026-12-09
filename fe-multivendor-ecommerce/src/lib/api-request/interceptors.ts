import { AxiosError, type AxiosInstance } from "axios";
import { HttpException } from "./http-exception";
import { sessionEvents } from "./auth-events";

/**
 * Tokens never reach the browser: this app's server keeps them in httpOnly cookies and refreshes them (once,
 * shared across tabs) before answering. So a 401 here means the session really is over.
 */
export function attachInterceptors(instance: AxiosInstance): void {
  instance.interceptors.response.use(
    (response) => {
      const body = response.data as BackendSuccessResponse<unknown> | BackendErrorResponse | undefined;
      if (body && body.status === false) throw toException(response.status, body);
      return response;
    },
    (error: unknown) => {
      if (!(error instanceof AxiosError) || !error.response) throw HttpException.noConnection();
      const body = error.response.data as BackendErrorResponse | undefined;
      if (error.response.status === 401 && !isSignInCall(error.config?.url)) sessionEvents.expired();
      throw toException(error.response.status, body);
    },
  );
}

function toException(status: number, body: BackendErrorResponse | undefined): HttpException {
  return new HttpException({
    status,
    code: body?.code ?? `HTTP_${status}`,
    message: body?.message ?? "Something went wrong. Please try again.",
    fieldErrors: body?.errors,
    traceId: body?.traceId,
  });
}

function isSignInCall(url: string | undefined): boolean {
  return url !== undefined && /\/auth\/(login|register|password\/)/.test(url);
}
