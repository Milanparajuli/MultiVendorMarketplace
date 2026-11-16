import { useTranslations } from "next-intl";

export default function HeroSection() {
  const t = useTranslations("home");
  return <section className="hero"><div className="hero-copy"><p className="eyebrow">{t("eyebrow")}</p><h1>{t("title")}<br /><em>{t("titleAccent")}</em></h1><p className="hero-text">{t("subtitle")}</p><a className="primary-button" href="#discover">{t("explore")} <span>↗</span></a><p className="hero-proof">{t("proof")}</p></div><div className="hero-art" aria-hidden="true"><div className="sun" /><div className="arch arch-one" /><div className="arch arch-two" /><div className="vase vase-one" /><div className="vase vase-two" /><div className="leaf leaf-one" /><div className="leaf leaf-two" /></div></section>;
}
