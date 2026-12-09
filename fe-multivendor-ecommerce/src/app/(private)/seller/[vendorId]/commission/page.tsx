import { CommissionView } from "./_components/commission-view";

export const metadata = { title: "Commission" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/commission">) {
  const { vendorId } = await params;
  return <CommissionView vendorId={vendorId} />;
}
