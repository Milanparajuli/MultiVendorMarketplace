import { getTranslations } from "next-intl/server";
import { getOrders } from "./service/orders.server";

export default async function OrdersFeature() {
  const [t, orders] = await Promise.all([getTranslations("orders"), getOrders()]);
  return <section className="section"><p className="eyebrow">{t("subtitle")}</p><h2>{t("title")}</h2>{orders.length === 0 ? <p className="hero-text">{t("empty")}</p> : <ul>{orders.map((order) => <li key={order.id}>{order.orderNumber}</li>)}</ul>}</section>;
}
