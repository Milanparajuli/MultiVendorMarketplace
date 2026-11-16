import { NextIntlClientProvider } from "next-intl";
import { getMessages, setRequestLocale } from "next-intl/server";
import { notFound } from "next/navigation";
import { isRTL, routing } from "@/i18n/routing";

export function generateStaticParams() {
  return routing.locales.map((locale) => ({ locale }));
}

export default async function LocaleLayout({ children, params }: LayoutProps<"/[locale]">) {
  const { locale } = await params;
  if (!routing.locales.includes(locale as "en" | "ne")) notFound();
  setRequestLocale(locale);
  return <html lang={locale} dir={isRTL(locale) ? "rtl" : "ltr"}><body><NextIntlClientProvider messages={await getMessages()}>{children}</NextIntlClientProvider></body></html>;
}
