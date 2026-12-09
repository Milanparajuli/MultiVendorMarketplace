import { PayoutsView } from "./_components/payouts-view";

export const metadata = { title: "Payout accounts" };

export default async function Page({ params }: PageProps<"/seller/[vendorId]/payouts">) {
  const { vendorId } = await params;
  return <PayoutsView vendorId={vendorId} />;
}
