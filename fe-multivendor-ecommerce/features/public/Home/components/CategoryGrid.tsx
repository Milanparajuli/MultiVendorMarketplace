import { useTranslations } from "next-intl";
import type { HomeCategoryKey } from "../schema/home.interface";

const categories: HomeCategoryKey[] = ["home", "style", "art", "wellness"];
const colors = ["sand", "rose", "blue", "sage"];
const icons = ["⌂", "✦", "◌", "✺"];

export default function CategoryGrid() {
  const t = useTranslations("home");
  return <section className="section" id="categories"><div className="section-heading"><div><p className="eyebrow">{t("categoriesEyebrow")}</p><h2>{t("categoriesTitle")} <em>{t("categoriesAccent")}</em></h2></div><a className="text-link" href="#discover">{t("viewCategories")} ↗</a></div><div className="category-grid">{categories.map((key, index) => <a className={`category-card ${colors[index]}`} href="#discover" key={key}><span className="category-icon">{icons[index]}</span><h3>{t(`categories.${key}`)}</h3><span className="arrow">↗</span></a>)}</div></section>;
}
