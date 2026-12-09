"use client";

import { ShieldX } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useAuth } from "@/providers/auth-context";

/** Signed in, but this area is not for this account: offer to sign in as someone else. */
export function NoAccess({ area }: { area: string }) {
  const { logout } = useAuth();
  return (
    <main className="flex min-h-svh flex-col items-center justify-center gap-4 bg-muted/40 p-6 text-center">
      <span className="flex size-12 items-center justify-center rounded-full bg-destructive/10 text-destructive">
        <ShieldX className="size-5" />
      </span>
      <h1 className="text-xl font-semibold">You cannot open the {area}</h1>
      <p className="max-w-sm text-sm text-muted-foreground">This account does not have access here. Sign in with an account that does.</p>
      <Button onClick={() => void logout()}>Sign in as someone else</Button>
    </main>
  );
}
