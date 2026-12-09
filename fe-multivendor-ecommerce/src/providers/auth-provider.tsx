"use client";

import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useSyncExternalStore } from "react";
import { toast } from "sonner";
import { publicRoutePath } from "@/config/route-paths";
import { sessionEvents } from "@/lib/api-request";
import { authService, hasSessionHint, SESSION_QUERY_KEY } from "@/lib/auth/auth.service";
import type { SessionUser } from "@/lib/auth/session-user";
import { AuthContext, type AuthContextValue, type AuthStatus } from "./auth-context";

const subscribeNothing = () => () => {};

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const router = useRouter();
  // null while rendering on the server, where the hint cookie cannot be read; re-read on every render after that.
  const hinted = useSyncExternalStore(subscribeNothing, hasSessionHint, () => null);

  const me = useQuery({
    queryKey: SESSION_QUERY_KEY,
    queryFn: async () => (await authService.me()).data,
    enabled: hinted === true,
    staleTime: 60_000,
    meta: { disableFailureToast: true },
  });

  const status: AuthStatus =
    hinted === null || (hinted && me.isPending) ? "idle" : me.data ? "authenticated" : "unauthenticated";

  const logout = useCallback(
    async (reason?: string) => {
      await authService.logout();
      queryClient.clear();
      if (reason) toast.info(reason);
      const callbackUrl = encodeURIComponent(window.location.pathname + window.location.search);
      router.replace(`${publicRoutePath.login}${reason ? `?callbackUrl=${callbackUrl}` : ""}`);
      router.refresh();
    },
    [queryClient, router],
  );

  const login = useCallback(
    (user: SessionUser) => {
      queryClient.setQueryData(SESSION_QUERY_KEY, user);
    },
    [queryClient],
  );

  useEffect(
    () => sessionEvents.onExpired(() => {
      if (status === "authenticated") void logout("Your session has ended. Please sign in again.");
    }),
    [logout, status],
  );

  const value = useMemo<AuthContextValue>(() => ({ user: me.data ?? null, status, login, logout }), [me.data, status, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}
