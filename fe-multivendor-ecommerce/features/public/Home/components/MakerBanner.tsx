import { useTranslations } from "next-intl";

export default function MakerBanner() {
  const t = useTranslations("home");
  return <section className="maker-banner" id="makers"><div><p className="eyebrow">{t("makersEyebrow")}</p><h2>{t("makersTitle")}<br /><em>{t("makersAccent")}</em></h2><p>{t("makersDescription")}</p><a className="secondary-button" href="#categories">{t("meetMakers")} <span>↗</span></a></div><div className="maker-art" aria-hidden="true"><span>small<br />is<br /><b>beautiful</b></span></div></section>;
}
