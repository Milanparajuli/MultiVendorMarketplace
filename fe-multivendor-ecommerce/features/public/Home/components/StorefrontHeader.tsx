"use client";

import { useTranslations } from "next-intl";
import { Link } from "@/i18n/navigation";
import { publicRoutePath } from "@/router";
import { useGetCart } from "@/features/public/Cart/service/cart.query";

interface StorefrontHeaderProps {
  cartCount: number;
}

export default function StorefrontHeader({ cartCount }: StorefrontHeaderProps) {
  const t = useTranslations("home");
  const common = useTranslations("common");
  const cart = useGetCart();
  const itemCount = cart.data?.totalItems ?? cartCount;
  return <header className="site-header"><Link className="brand" href={publicRoutePath.home}>{common("brand")}</Link><nav className="main-nav" aria-label={common("brand")}><a href="#categories">{t("categoriesTitle")}</a><a href="#discover">{t("editTitle")}</a><Link href={publicRoutePath.login}>{common("signIn")}</Link></nav><Link className="bag-button" href={publicRoutePath.cart}>{common("bag")} <b>{itemCount}</b></Link></header>;
}
