"use client";

import { AlertTriangle, CalendarClock, CircleCheck, Loader2, Plus, Store, Wallet } from "lucide-react";
import Link from "next/link";
import { BentoCard } from "@/components/bento/bento-card";
import { BentoGrid } from "@/components/bento/bento-grid";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { StatCard } from "@/components/shared/stat-card";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { privateRoutePath } from "@/config/route-paths";
import { formatCurrency, formatNumber } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { usePlans, usePlatformJobs, useTenantCount } from "../../_service/platform.query";
import { PlanDistribution } from "./plan-distribution";

const p = privateRoutePath.platform;

export function PlatformOverviewView() {
  const { user } = useAuth();
  const active = useTenantCount("ACTIVE");
  const provisioning = useTenantCount("PROVISIONING");
  const overdue = useTenantCount("OVERDUE");
  const suspended = useTenantCount("SUSPENDED");
  const plans = usePlans();
  const jobs = usePlatformJobs();

  const monthly = plans.data?.reduce((sum, plan) => sum + plan.monthlyPrice * plan.tenantCount, 0);
  const attention = (overdue.data ?? 0) + (suspended.data ?? 0);
  const failingJobs = jobs.data?.filter((j) => j.marketplacesFailing > 0 || j.pausedEverywhere) ?? [];

  return (
    <>
      <PageHeader
        title={user ? `Hello, ${user.fullName.split(" ")[0]}` : "Overview"}
        description="How the platform's marketplaces are doing."
        actions={<Button asChild><Link href={p.newMarketplace}><Plus /> New marketplace</Link></Button>}
      />
      <BentoGrid>
        <div className="lg:col-span-3 md:col-span-3"><StatCard title="Active marketplaces" value={formatNumber(active.data ?? 0)} icon={CircleCheck} isLoading={active.isLoading} /></div>
        <div className="lg:col-span-3 md:col-span-3"><StatCard title="Being set up" value={formatNumber(provisioning.data ?? 0)} icon={Loader2} isLoading={provisioning.isLoading} /></div>
        <div className="lg:col-span-3 md:col-span-3">
          <StatCard title="Need attention" value={formatNumber(attention)} hint={`${overdue.data ?? 0} overdue · ${suspended.data ?? 0} suspended`} icon={AlertTriangle} isLoading={overdue.isLoading || suspended.isLoading} />
        </div>
        <div className="lg:col-span-3 md:col-span-3">
          <StatCard title="Plan fees a month" value={formatCurrency(monthly ?? 0)} hint="Marketplaces that are not closed" icon={Wallet} isLoading={plans.isLoading} />
        </div>

        <BentoCard title="Marketplaces by plan" colSpan={6} rowSpan={2} action={<Button variant="link" size="sm" asChild><Link href={p.plans}>Plans</Link></Button>}>
          {plans.isLoading ? <Skeleton className="h-40" /> : plans.data?.length ? <PlanDistribution plans={plans.data} /> : (
            <EmptyState icon={Store} title="No plans yet" description="Create a plan, then your first marketplace." action={<Button size="sm" asChild><Link href={p.newPlan}>New plan</Link></Button>} className="py-6" />
          )}
        </BentoCard>

        <BentoCard title="Background jobs" description="Paused, or failing in some marketplace" colSpan={6} rowSpan={2} action={<Button variant="link" size="sm" asChild><Link href={p.jobs}>All jobs</Link></Button>}>
          {jobs.isLoading ? <Skeleton className="h-40" /> : failingJobs.length === 0 ? (
            <EmptyState icon={CalendarClock} title="All jobs are running normally" className="py-6" />
          ) : (
            <ul className="divide-y">
              {failingJobs.map((job) => (
                <li key={job.key} className="flex items-center justify-between gap-2 py-2.5 text-sm">
                  <span className="font-mono text-xs">{job.key}</span>
                  <span className="text-muted-foreground">
                    {job.pausedEverywhere ? "Paused everywhere" : `Failing in ${job.marketplacesFailing}`}
                  </span>
                </li>
              ))}
            </ul>
          )}
        </BentoCard>
      </BentoGrid>
    </>
  );
}
