"use client";

import { notFound } from "next/navigation";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { useCatalogue, usePlans } from "../../_service/platform.query";
import { PlanForm } from "./plan-form";

/** New plan when planId is absent, else edits that plan. */
export function PlanEditorView({ planId }: { planId?: string }) {
  const catalogue = useCatalogue();
  const plans = usePlans();
  if (catalogue.isLoading || (planId && plans.isLoading)) return <PageSkeleton />;
  if (!catalogue.data || (planId && !plans.data)) return <ErrorState onRetry={() => { void catalogue.refetch(); void plans.refetch(); }} />;
  const plan = planId ? plans.data?.find((p) => p.id === planId) : undefined;
  if (planId && !plan) notFound();
  return (
    <>
      <PageHeader
        title={plan ? `Edit ${plan.name}` : "New plan"}
        description={plan && plan.tenantCount > 0 ? `${plan.tenantCount} marketplace(s) use this plan; they follow your changes within seconds.` : undefined}
      />
      <PlanForm key={plan?.id ?? "new"} catalogue={catalogue.data} plan={plan} />
    </>
  );
}
