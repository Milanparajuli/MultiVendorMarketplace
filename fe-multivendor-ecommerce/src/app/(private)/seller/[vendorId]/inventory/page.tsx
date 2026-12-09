import { StockView } from "./_components/stock-view";

export const metadata = { title: "Stock" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/inventory">) {
  const { vendorId } = await params;
  return <StockView vendorId={vendorId} />;
}
