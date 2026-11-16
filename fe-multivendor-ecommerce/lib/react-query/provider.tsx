"use client";

import { QueryClientProvider } from "@tanstack/react-query";
import { getQueryClient } from ".";

export default function QueryProvider({ children }: Readonly<{ children: React.ReactNode }>) {
  return <QueryClientProvider client={getQueryClient()}>{children}</QueryClientProvider>;
}
