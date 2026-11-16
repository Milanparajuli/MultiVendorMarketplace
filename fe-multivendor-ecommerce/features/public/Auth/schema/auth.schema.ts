import type { useTranslations } from "next-intl";
import { z } from "zod";

type Translation = ReturnType<typeof useTranslations>;

export const loginFormInitialValues = { email: "", password: "" };

export const getLoginFormSchema = (t: Translation) => z.object({
  email: z.string().email(t("validation.email")),
  password: z.string().min(1, t("validation.password")),
});
