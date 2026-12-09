"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { type ForgotPasswordInput, forgotPasswordSchema } from "../_schema/auth.schema";
import { useForgotPassword } from "../_service/auth.query";

/** Step 1. The answer is the same whether or not the address has an account, so always move on to step 2. */
export function ForgotPasswordRequestForm({ onSent }: { onSent: (email: string) => void }) {
  const mutation = useForgotPassword();
  const form = useForm<ForgotPasswordInput>({ resolver: zodResolver(forgotPasswordSchema), defaultValues: { email: "" } });
  const onSubmit = form.handleSubmit((values) => mutation.mutate(values, { onSuccess: () => onSent(values.email) }));
  return (
    <form onSubmit={onSubmit} noValidate>
      <FieldGroup>
        <FormTextField control={form.control} name="email" label="Email" type="email" autoComplete="email" />
        <Button type="submit" size="lg" className="w-full" disabled={mutation.isPending}>
          {mutation.isPending ? "Sending…" : "Email me a code"}
        </Button>
      </FieldGroup>
    </form>
  );
}
