"use client";

import { createContext, useContext } from "react";
import type { SessionUser } from "@/lib/auth/session-user";

export type AuthStatus = "idle" | "authenticated" | "unauthenticated";

export interface AuthContextValue {
  user: SessionUser | null;
  status: AuthStatus;
  /** After a successful sign-in or registration: remember the user the API returned. */
  login: (user: SessionUser) => void;
  /** Ends the session and goes to the sign-in page, optionally explaining why. */
  logout: (reason?: string) => Promise<void>;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error("useAuth must be used inside <AuthProvider>");
  return value;
}
