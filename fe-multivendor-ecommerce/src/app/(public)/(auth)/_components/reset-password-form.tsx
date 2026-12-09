"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { publicRoutePath } from "@/config/route-paths";
import { type ResetPasswordInput, resetPasswordSchema } from "../_schema/auth.schema";
import { useResetPassword } from "../_service/auth.query";

/** Step 2: the emailed code and a new password. Every device is signed out, so sign in again afterwards. */
export function ResetPasswordForm({ email, onStartOver }: { email: string; onStartOver: () => void }) {
  const router = useRouter();
  const mutation = useResetPassword();
  const form = useForm<ResetPasswordInput>({
    resolver: zodResolver(resetPasswordSchema),
    defaultValues: { email, code: "", newPassword: "", confirmPassword: "" },
  });
  const onSubmit = form.handleSubmit((values) => mutation.mutate(values, { onSuccess: () => router.replace(publicRoutePath.login) }));
  return (
    <form onSubmit={onSubmit} noValidate>
      <FieldGroup>
        <FormTextField control={form.control} name="code" label="Code from the email" autoComplete="one-time-code" placeholder="6 digits" />
        <FormTextField control={form.control} name="newPassword" label="New password" type="password" autoComplete="new-password" description="At least 10 characters, with a letter and a number." />
        <FormTextField control={form.control} name="confirmPassword" label="Repeat the new password" type="password" autoComplete="new-password" />
        <Button type="submit" size="lg" className="w-full" disabled={mutation.isPending}>
          {mutation.isPending ? "Saving…" : "Set new password"}
        </Button>
        <Button type="button" variant="link" onClick={onStartOver}>Use a different email or get a new code</Button>
      </FieldGroup>
    </form>
  );
}
