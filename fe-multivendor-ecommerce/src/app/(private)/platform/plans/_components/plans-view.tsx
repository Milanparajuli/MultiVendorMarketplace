"use client";

import { Boxes, Pencil, Plus } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatNumber } from "@/lib/utils";
import { FEATURE_LABEL, QUOTA_LABEL } from "../../_constants/platform.constants";
import { QUOTAS } from "../../_schema/platform.schema";
import { usePlans } from "../../_service/platform.query";

export function PlansView() {
  const { data, isLoading, refetch } = usePlans();
  const newButton = (
    <Button asChild>
      <Link href={privateRoutePath.platform.newPlan}><Plus /> New plan</Link>
    </Button>
  );
  if (isLoading) return <PageSkeleton />;
  if (!data) return <ErrorState onRetry={() => void refetch()} />;
  return (
    <>
      <PageHeader title="Plans" description="What each marketplace can do and what it pays. Changes apply at once to every marketplace on a plan." actions={newButton} />
      {data.length === 0 ? (
        <div className="rounded-2xl border bg-card"><EmptyState icon={Boxes} title="No plans yet" description="Create a plan before creating marketplaces." action={newButton} /></div>
      ) : (
        <div className="grid gap-4 md:grid-cols-2 md:gap-6 xl:grid-cols-3">
          {data.map((plan) => (
            <article key={plan.id} className="flex flex-col gap-4 rounded-2xl border bg-card p-5 shadow-sm">
              <header className="flex items-start justify-between gap-2">
                <div>
                  <div className="flex items-center gap-2">
                    <h2 className="font-semibold">{plan.name}</h2>
                    {!plan.active && <Badge variant="secondary" className="rounded-full">Hidden</Badge>}
                  </div>
                  <p className="text-xs text-muted-foreground">{plan.code}</p>
                </div>
                <Button variant="ghost" size="icon-sm" aria-label={`Edit ${plan.name}`} asChild>
                  <Link href={privateRoutePath.platform.plan(plan.id)}><Pencil /></Link>
                </Button>
              </header>
              <p>
                <span className="text-3xl font-semibold tracking-tight">{formatCurrency(plan.monthlyPrice)}</span>
                <span className="text-sm text-muted-foreground"> / month</span>
              </p>
              {plan.description && <p className="text-sm text-muted-foreground">{plan.description}</p>}
              <dl className="grid grid-cols-3 gap-2 rounded-xl bg-muted/60 p-3 text-center">
                {QUOTAS.map((quota) => (
                  <div key={quota}>
                    <dt className="text-xs text-muted-foreground">{QUOTA_LABEL[quota]}</dt>
                    <dd className="font-medium">{plan.limits[quota] === undefined ? "∞" : formatNumber(plan.limits[quota])}</dd>
                  </div>
                ))}
              </dl>
              <ul className="flex flex-wrap gap-1.5">
                {plan.features.map((f) => <li key={f}><Badge variant="outline" className="rounded-full font-normal">{FEATURE_LABEL[f]}</Badge></li>)}
              </ul>
              <p className="mt-auto border-t pt-3 text-sm text-muted-foreground">
                {plan.tenantCount === 0 ? "No marketplaces yet" : `${formatNumber(plan.tenantCount)} marketplace${plan.tenantCount === 1 ? "" : "s"}`}
              </p>
            </article>
          ))}
        </div>
      )}
    </>
  );
}
