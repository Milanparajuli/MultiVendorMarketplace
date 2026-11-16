"use client";

import { useTranslations } from "next-intl";
import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import type { ILoginFormValues } from "../schema/auth.interface";
import { getLoginFormSchema, loginFormInitialValues } from "../schema/auth.schema";

export default function LoginForm() {
  const t = useTranslations("auth");
  const form = useForm<ILoginFormValues>({ resolver: zodResolver(getLoginFormSchema(t)), defaultValues: loginFormInitialValues });
  return <form className="auth-form" onSubmit={form.handleSubmit(() => undefined)}><label>{t("email")}<input type="email" {...form.register("email")} aria-invalid={Boolean(form.formState.errors.email)} aria-describedby="email-error" /></label>{form.formState.errors.email && <small id="email-error">{form.formState.errors.email.message}</small>}<label>{t("password")}<input type="password" {...form.register("password")} aria-invalid={Boolean(form.formState.errors.password)} aria-describedby="password-error" /></label>{form.formState.errors.password && <small id="password-error">{form.formState.errors.password.message}</small>}<button className="primary-button" type="submit">{t("submit")} <span>↗</span></button></form>;
}
