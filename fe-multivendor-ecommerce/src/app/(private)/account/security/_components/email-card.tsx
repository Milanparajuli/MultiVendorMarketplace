"use client";

import { useMutation, useQueryClient } from "@tanstack/react-query";
import { BadgeCheck, MailWarning } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { apiRequest, isHttpException } from "@/lib/api-request";
import { SESSION_QUERY_KEY } from "@/lib/auth/auth.service";
import type { SessionUser } from "@/lib/auth/session-user";
import { formatDateTime } from "@/lib/utils";
import { securityAPI } from "../_service/security.api";

/** Prove the email address is yours: a 6-digit code is emailed (at most one a minute). */
export function EmailCard({ user }: { user: SessionUser }) {
  const queryClient = useQueryClient();
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const send = useMutation({ mutationFn: () => apiRequest<{ expiresAt: string; resendAfter: string }>({ apiDetails: securityAPI.sendCode }) });
  const confirm = useMutation({
    mutationFn: (c: string) => apiRequest<SessionUser>({ apiDetails: securityAPI.confirmCode, body: { code: c } }),
    onSuccess: (res) => queryClient.setQueryData(SESSION_QUERY_KEY, res.data),
    onError: (e) => setError(isHttpException(e) ? e.message : "That code did not work."),
    meta: { disableFailureToast: true },
  });
  if (user.emailVerified) {
    return (
      <section className="flex items-center gap-3 rounded-2xl border bg-card p-5 shadow-sm">
        <BadgeCheck className="size-5 text-emerald-600" />
        <div><h2 className="font-medium">Email verified</h2><p className="text-sm text-muted-foreground">{user.email}</p></div>
      </section>
    );
  }
  return (
    <section className="grid gap-4 rounded-2xl border bg-card p-5 shadow-sm">
      <div className="flex items-start gap-3">
        <MailWarning className="mt-0.5 size-5 text-amber-600" />
        <div>
          <h2 className="font-medium">Verify your email</h2>
          <p className="text-sm text-muted-foreground">We send a code to {user.email}. A verified address lets you recover your account.</p>
        </div>
      </div>
      {!send.data ? (
        <Button className="w-fit" variant="outline" disabled={send.isPending} onClick={() => send.mutate()}>{send.isPending ? "Sending…" : "Email me a code"}</Button>
      ) : (
        <form className="flex flex-wrap items-start gap-2" onSubmit={(e) => { e.preventDefault(); if (/^\d{6}$/.test(code)) confirm.mutate(code); else setError("Enter the 6 digits from the email"); }}>
          <div className="grid gap-1">
            <Input value={code} onChange={(e) => { setCode(e.target.value.replace(/\D/g, "").slice(0, 6)); setError(null); }} inputMode="numeric" autoComplete="one-time-code" placeholder="6-digit code" aria-label="Code" aria-invalid={Boolean(error)} className="w-40 tracking-widest" />
            {error && <p className="text-sm text-destructive">{error}</p>}
            <p className="text-xs text-muted-foreground">Valid until {formatDateTime(send.data.data.expiresAt)}</p>
          </div>
          <Button type="submit" disabled={confirm.isPending}>{confirm.isPending ? "Checking…" : "Verify"}</Button>
          <Button type="button" variant="ghost" disabled={send.isPending} onClick={() => send.mutate()}>Send again</Button>
        </form>
      )}
    </section>
  );
}
