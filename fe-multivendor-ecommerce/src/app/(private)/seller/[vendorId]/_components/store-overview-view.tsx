"use client";

import { AlertTriangle, Boxes, CheckCircle2, CircleDashed, ClipboardList, Package, ShieldCheck, Truck } from "lucide-react";
import Link from "next/link";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { StatCard } from "@/components/shared/stat-card";
import { StatusBadge } from "@/components/shared/status-badge";
import { STORE_STATUS } from "@/components/shared/store-status";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { formatDate, formatNumber } from "@/lib/utils";
import { useMembership } from "../../_service/seller-membership";
import { useSellerCounts } from "../../_service/seller-overview.query";
import { usePayoutAccounts } from "../../_service/payout.query";
import { useVendor } from "../../_service/seller.query";
import type { Vendor } from "../../_schema/seller.schema";
import { ApplicationDialog } from "./application-dialog";

const MESSAGE: Record<string, { title: string; body: string }> = {
  PENDING_REVIEW: { title: "Your application is being reviewed", body: "The marketplace team checks your details. You will get a notification when they decide." },
  NEEDS_INFO: { title: "The reviewers need more information", body: "Update your application and send it back." },
  REJECTED: { title: "Your application was not approved", body: "You can apply again with corrected details." },
  SUSPENDED: { title: "Your store is suspended", body: "Your products are hidden and new orders are paused. Contact the marketplace." },
  TERMINATED: { title: "Your store is closed", body: "Only the final settlement remains." },
};

function Step({ done, children }: { done: boolean; children: React.ReactNode }) {
  return (
    <li className="flex items-start gap-2 text-sm">
      {done ? <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-emerald-600" /> : <CircleDashed className="mt-0.5 size-4 shrink-0 text-muted-foreground" />}
      <span className={done ? "text-muted-foreground line-through" : undefined}>{children}</span>
    </li>
  );
}

function Detail({ label, value }: { label: string; value: React.ReactNode }) {
  return <div><dt className="text-xs text-muted-foreground">{label}</dt><dd className="text-sm break-words whitespace-pre-line">{value || "—"}</dd></div>;
}

function ApplicationCard({ vendor }: { vendor: Vendor }) {
  return (
    <section className="rounded-2xl border bg-card p-5 shadow-sm">
      <h2 className="mb-3 text-sm font-medium text-muted-foreground">Application</h2>
      <dl className="grid gap-4 sm:grid-cols-2">
        <Detail label="Business" value={vendor.businessName} />
        <Detail label="Owner" value={vendor.ownerName} />
        <Detail label="Contact" value={`${vendor.contactEmail} · ${vendor.contactPhone}`} />
        <Detail label="Registration / PAN" value={[vendor.registrationNumber, vendor.taxNumber].filter(Boolean).join(" / ")} />
        <Detail label="Business address" value={vendor.businessAddress} />
        <Detail label="Pickup address" value={vendor.pickupAddress} />
        <Detail label="Sells" value={vendor.categories.map((c) => c.replace(/_/g, " ").toLowerCase()).join(", ")} />
        <Detail label="Submitted" value={vendor.submittedAt ? formatDate(vendor.submittedAt) : null} />
      </dl>
    </section>
  );
}

export function StoreOverviewView({ vendorId }: { vendorId: string }) {
  const vendor = useVendor(vendorId);
  const { membership, can } = useMembership(vendorId);
  const owner = membership?.role === "OWNER";
  const payouts = usePayoutAccounts(vendorId, owner);
  const selling = vendor.data?.status === "ACTIVE";
  const counts = useSellerCounts(vendorId, { orders: selling && can("MANAGE_ORDERS"), products: selling && can("MANAGE_PRODUCTS"), stock: selling && can("MANAGE_INVENTORY") });

  if (vendor.isLoading) return <PageSkeleton />;
  if (!vendor.data) return <ErrorState onRetry={() => void vendor.refetch()} />;
  const v = vendor.data;
  const s = privateRoutePath.seller;
  const message = MESSAGE[v.status];
  const verified = payouts.data?.some((p) => p.status === "VERIFIED") ?? false;
  const anyPayout = (payouts.data?.length ?? 0) > 0;

  return (
    <>
      <PageHeader
        title={v.store?.displayName ?? v.businessName}
        description={selling ? "Here is what needs you today." : undefined}
        actions={<StatusBadge value={v.status} map={STORE_STATUS} className="h-7 px-3" />}
      />
      {message && (
        <section className="flex flex-col gap-4 rounded-2xl border bg-card p-5 shadow-sm sm:flex-row sm:items-start sm:justify-between">
          <div className="space-y-1">
            <p className="flex items-center gap-2 font-medium"><AlertTriangle className="size-4 text-amber-600" /> {message.title}</p>
            <p className="text-sm text-muted-foreground">{message.body}</p>
            {v.statusReason && <p className="mt-2 rounded-lg bg-muted px-3 py-2 text-sm">{v.statusReason}</p>}
          </div>
          {v.status === "NEEDS_INFO" && owner && <ApplicationDialog vendor={v} />}
          {v.status === "REJECTED" && <Button variant="outline" asChild><Link href={s.apply}>Apply again</Link></Button>}
        </section>
      )}
      {owner && (v.status === "PENDING_REVIEW" || v.status === "NEEDS_INFO") && (
        <section className="rounded-2xl border bg-card p-5 shadow-sm">
          <h2 className="mb-3 font-medium">Before your store opens</h2>
          <ol className="space-y-2">
            <Step done>Send your application</Step>
            <Step done={anyPayout}>
              <Link className="text-primary hover:underline" href={s.payouts(vendorId)}>Add a payout account</Link> so the marketplace can pay you
            </Step>
            <Step done={verified}>Finance verifies the payout account</Step>
            <Step done={false}>The team approves your store</Step>
            <Step done={Boolean(v.store?.description)}>
              <Link className="text-primary hover:underline" href={s.profile(vendorId)}>Describe your store</Link> for shoppers
            </Step>
          </ol>
        </section>
      )}
      {selling && (
        <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
          {can("MANAGE_ORDERS") && (
            <>
              <Link href={s.orders(vendorId)}><StatCard title="To accept" value={formatNumber(counts.toAccept.data ?? 0)} hint="Accept within the deadline or they are cancelled" icon={ClipboardList} isLoading={counts.toAccept.isLoading} /></Link>
              <Link href={s.orders(vendorId)}><StatCard title="To pack and ship" value={formatNumber(counts.toShip.data ?? 0)} hint="Accepted orders" icon={Truck} isLoading={counts.toShip.isLoading} /></Link>
            </>
          )}
          {can("MANAGE_INVENTORY") && <Link href={s.inventory(vendorId)}><StatCard title="Low on stock" value={formatNumber(counts.lowStock.data ?? 0)} hint="At or below their threshold" icon={Boxes} isLoading={counts.lowStock.isLoading} /></Link>}
          {can("MANAGE_PRODUCTS") && (
            <Link href={s.products(vendorId)}>
              <StatCard title="Products on sale" value={formatNumber(counts.live.data ?? 0)} hint={`${formatNumber(counts.inReview.data ?? 0)} waiting for review`} icon={counts.inReview.data ? ShieldCheck : Package} isLoading={counts.live.isLoading} />
            </Link>
          )}
        </div>
      )}
      {owner && <ApplicationCard vendor={v} />}
    </>
  );
}
