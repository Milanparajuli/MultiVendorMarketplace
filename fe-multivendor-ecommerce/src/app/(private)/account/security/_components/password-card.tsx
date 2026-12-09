"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useMutation } from "@tanstack/react-query";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { apiRequest } from "@/lib/api-request";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { strongPassword } from "@/lib/forms/validators";
import { useAuth } from "@/providers/auth-context";
import { securityAPI } from "../_service/security.api";

const schema = z
  .object({ currentPassword: z.string().min(1, "Enter your current password").max(128), newPassword: strongPassword, confirm: z.string() })
  .refine((v) => v.newPassword === v.confirm, { path: ["confirm"], message: "The passwords do not match" })
  .refine((v) => v.newPassword !== v.currentPassword, { path: ["newPassword"], message: "Choose a different password" });

/** A new password signs out every session, this one included: the user signs in again with it. */
export function PasswordCard() {
  const { logout } = useAuth();
  const change = useMutation({
    mutationFn: (body: unknown) => apiRequest<null>({ apiDetails: securityAPI.changePassword, body }),
    meta: { disableSuccessToast: true },
  });
  const form = useForm<z.infer<typeof schema>>({ resolver: zodResolver(schema), defaultValues: { currentPassword: "", newPassword: "", confirm: "" } });
  const submit = form.handleSubmit((v) =>
    change.mutate(
      { currentPassword: v.currentPassword, newPassword: v.newPassword },
      {
        onSuccess: () => void logout("Password changed. Sign in with your new password."),
        onError: (e) => applyFieldErrors(e, form.setError, ["currentPassword", "newPassword"]),
      },
    ),
  );
  return (
    <form onSubmit={submit} noValidate className="grid gap-5 rounded-2xl border bg-card p-5 shadow-sm">
      <div>
        <h2 className="font-medium">Password</h2>
        <p className="text-sm text-muted-foreground">Changing it signs you out everywhere, including here.</p>
      </div>
      <FieldGroup>
        <FormTextField control={form.control} name="currentPassword" label="Current password" type="password" autoComplete="current-password" />
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="newPassword" label="New password" type="password" autoComplete="new-password" description="At least 10 characters, with a letter and a number" />
          <FormTextField control={form.control} name="confirm" label="New password again" type="password" autoComplete="new-password" />
        </div>
      </FieldGroup>
      <div className="flex justify-end"><Button type="submit" disabled={change.isPending}>{change.isPending ? "Changing…" : "Change password"}</Button></div>
    </form>
  );
}
