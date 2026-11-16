import { useTranslations } from "next-intl";
import { Link } from "@/i18n/navigation";
import { publicRoutePath } from "@/router";
import type { IHomeProduct } from "../schema/home.interface";
import StorefrontHeader from "./StorefrontHeader";
import HeroSection from "./HeroSection";
import CategoryGrid from "./CategoryGrid";
import ProductGrid from "./ProductGrid";
import MakerBanner from "./MakerBanner";

interface HomeViewProps {
  products: IHomeProduct[];
}

export default function HomeView({ products }: HomeViewProps) {
  const t = useTranslations("home");
  const common = useTranslations("common");
  return <main><div className="announcement">{t("announcement")}</div><StorefrontHeader cartCount={0} /><HeroSection /><CategoryGrid /><ProductGrid products={products} /><MakerBanner /><footer><Link className="brand" href={publicRoutePath.home}>{common("brand")}</Link><Link href={publicRoutePath.login}>{common("account")}</Link></footer></main>;
}
