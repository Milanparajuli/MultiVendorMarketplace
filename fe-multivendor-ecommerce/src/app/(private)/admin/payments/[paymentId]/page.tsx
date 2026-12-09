import { PaymentDetailView } from "../_components/payment-detail-view";

export const metadata = { title: "Payment" };

export default async function Page({ params }: PageProps<"/admin/payments/[paymentId]">) {
  const { paymentId } = await params;
  return <PaymentDetailView paymentId={paymentId} />;
}
