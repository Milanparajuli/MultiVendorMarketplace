"use client";

import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { useCurrentTenant } from "@/lib/site/use-current-tenant";
import { PaymentsTabs } from "../../_components/payments/payments-tabs";
import type { ManualMethod } from "../../_schema/payment.schema";
import { useInstructions, useProviders } from "../../_service/payment.query";
import { InstructionsCard } from "./instructions-card";
import { ProviderCard } from "./provider-card";

const PROVIDERS = [{ provider: "ESEWA", feature: "PAYMENT_ESEWA" }, { provider: "KHALTI", feature: "PAYMENT_KHALTI" }] as const;
const METHODS: { method: Exclude<ManualMethod, "CASH_ON_DELIVERY">; feature: string }[] = [
  { method: "BANK_TRANSFER", feature: "PAYMENT_BANK_TRANSFER" },
  { method: "QR", feature: "PAYMENT_FONEPAY" },
];

/** Only the methods the marketplace's plan includes are shown. */
export function PaymentSettingsView() {
  const tenant = useCurrentTenant();
  const providers = useProviders();
  const instructions = useInstructions();
  const features = tenant.data?.features ?? [];
  const online = PROVIDERS.filter((p) => features.includes(p.feature));
  const manual = METHODS.filter((m) => features.includes(m.feature));
  const cash = features.includes("CASH_ON_DELIVERY");
  const header = <PageHeader title="Payments" description="How customers can pay. Methods your plan does not include are hidden." />;
  if (tenant.isLoading || providers.isLoading || instructions.isLoading) return <>{header}<PaymentsTabs /><PageSkeleton /></>;
  if (providers.isError || instructions.isError) return <>{header}<PaymentsTabs /><ErrorState onRetry={() => { void providers.refetch(); void instructions.refetch(); }} /></>;
  return (
    <>
      {header}
      <PaymentsTabs />
      {online.length + manual.length === 0 && !cash && <EmptyState title="No payment methods in your plan" description="Ask the platform to add one." />}
      {online.length > 0 && (
        <div className="grid gap-3">
          <h2 className="text-sm font-medium text-muted-foreground">Online wallets</h2>
          <div className="grid gap-4 lg:grid-cols-2">
            {online.map((p) => <ProviderCard key={p.provider} provider={p.provider} versions={providers.data?.filter((c) => c.provider === p.provider) ?? []} />)}
          </div>
        </div>
      )}
      {manual.length > 0 && (
        <div className="grid gap-3">
          <h2 className="text-sm font-medium text-muted-foreground">Transfers and QR</h2>
          <div className="grid gap-4 lg:grid-cols-2">
            {manual.map((m) => <InstructionsCard key={m.method} method={m.method} current={instructions.data?.find((i) => i.method === m.method)} />)}
          </div>
        </div>
      )}
      {cash && (
        <p className="rounded-xl border bg-card px-4 py-3 text-sm text-muted-foreground">
          <span className="font-medium text-foreground">Cash on delivery</span> is offered at checkout; it needs no setup. Record the cash on the order when it reaches you.
        </p>
      )}
    </>
  );
}
