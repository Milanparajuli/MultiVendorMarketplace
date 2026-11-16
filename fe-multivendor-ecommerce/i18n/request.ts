import { getRequestConfig } from "next-intl/server";
import { messages } from "./messages";
import { routing } from "./routing";

export default getRequestConfig(async ({ requestLocale }) => {
  const requested = await requestLocale;
  const locale = routing.locales.includes(requested as "en" | "ne")
    ? (requested as keyof typeof messages)
    : routing.defaultLocale;
  return { locale, messages: messages[locale] };
});
