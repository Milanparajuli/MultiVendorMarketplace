"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { publicRoutePath } from "@/config/route-paths";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { useAuth } from "@/providers/auth-context";
import { type RegisterInput, registerSchema } from "../_schema/auth.schema";
import { useRegister } from "../_service/auth.query";

const FIELDS = ["fullName", "email", "phone", "password"] as const;

export function RegisterForm() {
  const router = useRouter();
  const { login } = useAuth();
  const mutation = useRegister();
  const form = useForm<RegisterInput>({ resolver: zodResolver(registerSchema), defaultValues: { fullName: "", email: "", phone: "", password: "" } });

  const onSubmit = form.handleSubmit((values) =>
    mutation.mutate(values, {
      onSuccess: ({ data }) => {
        login(data.user);
        router.replace(publicRoutePath.home);
        router.refresh();
      },
      onError: (error) => applyFieldErrors(error, form.setError, FIELDS),
    }),
  );

  return (
    <form onSubmit={onSubmit} noValidate>
      <FieldGroup>
        <FormTextField control={form.control} name="fullName" label="Full name" autoComplete="name" />
        <FormTextField control={form.control} name="email" label="Email" type="email" autoComplete="email" />
        <FormTextField control={form.control} name="phone" label="Phone" type="tel" autoComplete="tel" placeholder="+9779812345678" />
        <FormTextField control={form.control} name="password" label="Password" type="password" autoComplete="new-password" description="At least 10 characters, with a letter and a number." />
        <Button type="submit" size="lg" className="w-full" disabled={mutation.isPending}>
          {mutation.isPending ? "Creating your account…" : "Create account"}
        </Button>
      </FieldGroup>
    </form>
  );
}
