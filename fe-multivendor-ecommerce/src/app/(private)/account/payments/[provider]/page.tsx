import { notFound } from "next/navigation";
import { Suspense } from "react";
import { PaymentReturnView } from "../../_components/payment-return-view";

export const metadata = { title: "Payment" };

export default async function Page({ params }: PageProps<"/account/payments/[provider]">) {
  const { provider } = await params;
  if (provider !== "esewa" && provider !== "khalti") notFound();
  return <Suspense><PaymentReturnView provider={provider} /></Suspense>;
}
