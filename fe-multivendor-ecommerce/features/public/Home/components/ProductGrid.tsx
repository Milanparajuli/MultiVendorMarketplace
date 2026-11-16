"use client";

import { useFormatter, useTranslations } from "next-intl";
import type { IHomeProduct } from "../schema/home.interface";
import { useAddToCart } from "@/features/public/Cart/service/cart.query";

interface ProductGridProps {
  products: IHomeProduct[];
}

export default function ProductGrid({ products }: ProductGridProps) {
  const t = useTranslations("home");
  const format = useFormatter();
  const addToCart = useAddToCart();
  return <section className="section product-section" id="discover"><div className="section-heading"><div><p className="eyebrow">{t("editEyebrow")}</p><h2>{t("editTitle")} <em>{t("editAccent")}</em></h2></div></div><div className="product-grid">{products.map((product) => <article className="product-card" key={product.key}><div className={`product-image ${product.color}`}><div className="product-shape" /></div><div className="product-info"><p className="product-category">{t("seller", { seller: product.seller })}</p><h3>{t(`products.${product.key}`)}</h3><div className="price-row"><strong>{format.number(product.price.amount, { style: "currency", currency: product.price.currency })}</strong><button className="add-button" onClick={() => addToCart.mutate({ productKey: product.key, quantity: 1 })} disabled={addToCart.isPending} aria-label={`${t("products." + product.key)} +`}>+</button></div></div></article>)}</div></section>;
}
