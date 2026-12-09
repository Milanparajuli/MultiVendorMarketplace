"use client";

import { ArrowLeft, ExternalLink } from "lucide-react";
import Link from "next/link";
import { BentoCard } from "@/components/bento/bento-card";
import { BentoGrid } from "@/components/bento/bento-grid";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { privateRoutePath } from "@/config/route-paths";
import { marketplaceHost, marketplaceUrl } from "@/lib/site/site";
import { formatCurrency, formatDate, formatDateTime } from "@/lib/utils";
import { TENANT_STATUS } from "../../_constants/platform.constants";
import { useCatalogue, usePlans } from "../../_service/platform.query";
import { useTenant } from "../_service/marketplace.query";
import { ChangePlanDialog } from "./change-plan-dialog";
import { DomainsPanel } from "./domains-panel";
import { JobsPanel } from "./jobs-panel";
import { FeaturesPanel, LimitsPanel, SettingsPanel } from "./entitlement-panels";
import { LifecycleActions } from "./lifecycle-actions";
import { ProfileDialog } from "./profile-dialog";
import { ProvisioningCard } from "./provisioning-card";

function Detail({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex justify-between gap-4 py-1.5 text-sm">
      <dt className="text-muted-foreground">{label}</dt>
      <dd className="min-w-0 truncate text-right">{children}</dd>
    </div>
  );
}

export function MarketplaceDetailView({ tenantId }: { tenantId: string }) {
  const tenant = useTenant(tenantId);
  const catalogue = useCatalogue();
  const plans = usePlans();

  if (tenant.isLoading || catalogue.isLoading) return <PageSkeleton />;
  if (!tenant.data || !catalogue.data) return <ErrorState onRetry={() => { void tenant.refetch(); void catalogue.refetch(); }} />;

  const t = tenant.data;
  const plan = plans.data?.find((p) => p.code === t.plan.code);
  const overridesCount = t.overrides.length;

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.platform.marketplaces}><ArrowLeft /> Marketplaces</Link>
      </Button>
      <PageHeader
        title={t.name}
        description={marketplaceHost(t.slug)}
        actions={
          <>
            <StatusBadge value={t.status} map={TENANT_STATUS} className="h-7 px-3" />
            {t.status === "ACTIVE" && (
              <Button variant="outline" size="sm" asChild>
                <a href={marketplaceUrl(t.slug)} target="_blank" rel="noopener noreferrer"><ExternalLink /> Open</a>
              </Button>
            )}
            <LifecycleActions tenant={t} />
          </>
        }
      />

      {t.status === "PROVISIONING" && <ProvisioningCard tenant={t} />}
      {t.statusReason && t.status !== "ACTIVE" && t.status !== "PROVISIONING" && (
        <p className="rounded-xl border bg-card px-4 py-3 text-sm"><span className="font-medium">Reason: </span>{t.statusReason}</p>
      )}

      <BentoGrid>
        <BentoCard title="Plan" colSpan={4} action={<ChangePlanDialog tenant={t} plans={plans.data ?? []} />}>
          <p className="text-2xl font-semibold tracking-tight">{t.plan.name}</p>
          <p className="text-sm text-muted-foreground">{plan ? `${formatCurrency(plan.monthlyPrice)} a month` : t.plan.code}</p>
          <p className="mt-3 text-sm text-muted-foreground">
            {t.entitlements.features.length} features on
            {overridesCount > 0 && ` · ${overridesCount} override${overridesCount === 1 ? "" : "s"}`}
          </p>
        </BentoCard>
        <BentoCard title="Business" colSpan={4} action={t.status !== "TERMINATED" && <ProfileDialog tenant={t} />}>
          <dl className="divide-y">
            <Detail label="Legal name">{t.legalName}</Detail>
            <Detail label="Email">{t.contactEmail}</Detail>
            <Detail label="Phone">{t.contactPhone}</Detail>
          </dl>
        </BentoCard>
        <BentoCard title="History" colSpan={4}>
          <dl className="divide-y">
            <Detail label="Created">{formatDateTime(t.createdAt)}</Detail>
            <Detail label="Opened">{t.activatedAt ? formatDate(t.activatedAt) : "Not yet"}</Detail>
            <Detail label="Rules version">{t.entitlements.version}</Detail>
          </dl>
        </BentoCard>
      </BentoGrid>

      <Tabs defaultValue="features" className="gap-4">
        <TabsList>
          <TabsTrigger value="features">Features</TabsTrigger>
          <TabsTrigger value="limits">Limits</TabsTrigger>
          <TabsTrigger value="rules">Business rules</TabsTrigger>
          <TabsTrigger value="domains">Domains</TabsTrigger>
          <TabsTrigger value="jobs">Jobs</TabsTrigger>
        </TabsList>
        <div className="rounded-2xl border bg-card p-5 shadow-sm">
          <TabsContent value="features"><FeaturesPanel tenant={t} catalogue={catalogue.data} plan={plan} /></TabsContent>
          <TabsContent value="limits"><LimitsPanel tenant={t} catalogue={catalogue.data} plan={plan} /></TabsContent>
          <TabsContent value="rules"><SettingsPanel tenant={t} catalogue={catalogue.data} plan={plan} /></TabsContent>
          <TabsContent value="domains"><DomainsPanel tenant={t} /></TabsContent>
          <TabsContent value="jobs"><JobsPanel tenantId={t.id} /></TabsContent>
        </div>
      </Tabs>
    </>
  );
}
