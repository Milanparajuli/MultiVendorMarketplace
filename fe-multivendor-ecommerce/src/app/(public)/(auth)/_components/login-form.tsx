"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { publicRoutePath } from "@/config/route-paths";
import { useAuth } from "@/providers/auth-context";
import { type LoginInput, loginSchema } from "../_schema/auth.schema";
import { landingFor } from "../_service/auth.redirect";
import { useLogin } from "../_service/auth.query";

export function LoginForm() {
  const router = useRouter();
  const callbackUrl = useSearchParams().get("callbackUrl");
  const { login } = useAuth();
  const mutation = useLogin();
  const form = useForm<LoginInput>({ resolver: zodResolver(loginSchema), defaultValues: { email: "", password: "" } });

  const onSubmit = form.handleSubmit((values) =>
    mutation.mutate(values, {
      onSuccess: ({ data }) => {
        login(data.user);
        router.replace(landingFor(data.user, callbackUrl));
        router.refresh();
      },
    }),
  );

  return (
    <form onSubmit={onSubmit} noValidate>
      <FieldGroup>
        <FormTextField control={form.control} name="email" label="Email" type="email" autoComplete="email" />
        <FormTextField control={form.control} name="password" label="Password" type="password" autoComplete="current-password" />
        <div className="-mt-2 text-right">
          <Link href={publicRoutePath.forgotPassword} className="text-sm text-primary hover:underline">Forgot your password?</Link>
        </div>
        <Button type="submit" size="lg" className="w-full" disabled={mutation.isPending}>
          {mutation.isPending ? "Signing in…" : "Sign in"}
        </Button>
      </FieldGroup>
    </form>
  );
}
