"use client";

import { publicRoutePath } from "@/router";

export type AuthStatus = "loading" | "authenticated" | "unauthenticated";

let status: AuthStatus = "loading";

export const authService = {
  getStatus: () => status,
  setStatus: (nextStatus: AuthStatus) => { status = nextStatus; },
  handleUnauthorized: () => {
    status = "unauthenticated";
    window.location.assign(publicRoutePath.login);
  },
};
