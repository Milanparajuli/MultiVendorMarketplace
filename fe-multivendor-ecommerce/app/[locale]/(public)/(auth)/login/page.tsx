import { Link } from "@/i18n/navigation";
import { publicRoutePath } from "@/router";
import LoginForm from "@/features/public/Auth/components/LoginForm";
import { useTranslations } from "next-intl";

export default function LoginPage() {
  const t = useTranslations("auth");
  return <main className="auth-page"><Link className="brand" href={publicRoutePath.home}>market<span>folk</span></Link><section className="auth-card"><p className="eyebrow">{t("title")}</p><h1>{t("heading")}<br /><em>{t("headingAccent")}</em></h1><LoginForm /></section></main>;
}
