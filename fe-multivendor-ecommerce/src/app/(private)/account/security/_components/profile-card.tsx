"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { apiRequest } from "@/lib/api-request";
import { SESSION_QUERY_KEY } from "@/lib/auth/auth.service";
import type { SessionUser } from "@/lib/auth/session-user";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { personName } from "@/lib/forms/validators";
import { securityAPI } from "../_service/security.api";

const schema = z.object({
  fullName: personName.regex(/^[^\p{Cc}]+$/u, "Remove special characters"),
  phone: z.string().trim().regex(/^(\+?[1-9][0-9]{6,14})?$/, "Enter a valid phone number, e.g. +9779812345678"),
});

export function ProfileCard({ user }: { user: SessionUser }) {
  const queryClient = useQueryClient();
  const save = useMutation({
    mutationFn: (body: unknown) => apiRequest<SessionUser>({ apiDetails: securityAPI.updateMe, body }),
    onSuccess: (res) => queryClient.setQueryData(SESSION_QUERY_KEY, res.data),
  });
  const form = useForm<z.infer<typeof schema>>({ resolver: zodResolver(schema), values: { fullName: user.fullName, phone: user.phone ?? "" } });
  const submit = form.handleSubmit((v) => save.mutate({ fullName: v.fullName, phone: v.phone || null }, { onError: (e) => applyFieldErrors(e, form.setError, ["fullName", "phone"]) }));
  return (
    <form onSubmit={submit} noValidate className="grid gap-5 rounded-2xl border bg-card p-5 shadow-sm">
      <div>
        <h2 className="font-medium">Profile</h2>
        <p className="text-sm text-muted-foreground">Signed in as {user.email}</p>
      </div>
      <FieldGroup>
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="fullName" label="Full name" autoComplete="name" />
          <FormTextField control={form.control} name="phone" label="Phone (optional)" type="tel" autoComplete="tel" />
        </div>
      </FieldGroup>
      <div className="flex justify-end"><Button type="submit" disabled={save.isPending || !form.formState.isDirty}>{save.isPending ? "Saving…" : "Save"}</Button></div>
    </form>
  );
}
