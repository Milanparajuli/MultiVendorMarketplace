import { defineRouting } from "next-intl/routing";

export const routing = defineRouting({
  locales: ["en", "ne"],
  defaultLocale: "en",
  localePrefix: "as-needed",
});

export const RTL_LOCALES: readonly string[] = [];
export const isRTL = (locale: string) => RTL_LOCALES.includes(locale);
