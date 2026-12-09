import { MutationCache, QueryCache, QueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { isHttpException } from "@/lib/api-request";

declare module "@tanstack/react-query" {
  interface Register {
    queryMeta: { disableFailureToast?: boolean };
    mutationMeta: { disableFailureToast?: boolean; disableSuccessToast?: boolean };
  }
}

/** Errors and successes are announced here, once, for the whole app: features do not catch and toast. */
function announceError(error: unknown): void {
  if (!isHttpException(error)) {
    toast.error("Something went wrong. Please try again.");
    return;
  }
  if (error.status === 401) return; // the session handler signs the user out with its own message
  if (error.noConnection) {
    toast.error(error.message, { id: "no-connection" });
    return;
  }
  // Field errors of a validation failure sit under their inputs; others (e.g. "not ready for review") say here what is missing.
  const details = error.code === "VALIDATION_FAILED" ? [] : error.fieldErrors.slice(0, 4).map((f) => `${f.field.replace(/([A-Z])/g, " $1").toLowerCase()} ${f.message}`);
  const reference = error.traceId ? `Reference: ${error.traceId}` : null;
  toast.error(error.message, { description: [...details, reference].filter(Boolean).join(" · ") || undefined });
}

export function createQueryClient(): QueryClient {
  return new QueryClient({
    queryCache: new QueryCache({
      onError: (error, query) => {
        if (!query.meta?.disableFailureToast) announceError(error);
      },
    }),
    mutationCache: new MutationCache({
      onError: (error, _variables, _context, mutation) => {
        if (!mutation.meta?.disableFailureToast) announceError(error);
      },
      onSuccess: (data, _variables, _context, mutation) => {
        if (mutation.meta?.disableSuccessToast) return;
        const message = (data as BackendSuccessResponse<unknown> | undefined)?.message;
        if (message) toast.success(message);
      },
    }),
    defaultOptions: {
      queries: { retry: false, refetchOnWindowFocus: false, staleTime: 5_000 },
    },
  });
}
