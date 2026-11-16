import { getFormatter } from "next-intl/server";
import type { IMoney } from "@/features/public/Catalog/schema/catalog.interface";

export default async function PriceTag({ value }: { value: IMoney }) {
  const format = await getFormatter();
  return <span>{format.number(value.amount, { style: "currency", currency: value.currency })}</span>;
}
