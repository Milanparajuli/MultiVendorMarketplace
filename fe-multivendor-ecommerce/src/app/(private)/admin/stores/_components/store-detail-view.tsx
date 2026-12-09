"use client";

import { ArrowLeft, Ban, Play, XCircle } from "lucide-react";
import Link from "next/link";
import { BentoCard } from "@/components/bento/bento-card";
import { BentoGrid } from "@/components/bento/bento-grid";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { hasAnyRole } from "@/lib/auth/session-user";
import { formatDate, formatDateTime } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { useStore } from "../../_service/admin-shared.query";
import { STORE_STATUS } from "../_constants/store.constants";
import { usePayoutAccounts, useStoreAction, useStoreHistory } from "../_service/store.query";
import { PayoutAccountsCard } from "./payout-accounts-card";
import { ReviewDialog } from "./review-dialog";

/** Applications name what they sell as codes ("HOME_KITCHEN"); show them as words. */
const codeLabel = (code: string) => code.charAt(0) + code.slice(1).toLowerCase().replace(/_/g, " ");

function Row({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="grid grid-cols-[8rem_1fr] gap-2 py-1.5 text-sm">
      <dt className="text-muted-foreground">{label}</dt>
      <dd className="min-w-0 break-words">{value || "—"}</dd>
    </div>
  );
}

export function StoreDetailView({ vendorId }: { vendorId: string }) {
  const { user } = useAuth();
  const isAdmin = hasAnyRole(user, "ADMIN");
  const finance = hasAnyRole(user, "ADMIN", "FINANCE");
  const reviewer = hasAnyRole(user, "ADMIN", "MODERATOR");
  const store = useStore(vendorId);
  const history = useStoreHistory(vendorId);
  const payouts = usePayoutAccounts(vendorId, finance);
  const action = useStoreAction(vendorId);

  if (store.isLoading) return <PageSkeleton />;
  if (!store.data) return <ErrorState onRetry={() => void store.refetch()} />;
  const s = store.data;
  const reason = (kind: "suspend" | "reinstate" | "terminate") => (r: string) => action.mutateAsync({ action: kind, reason: r });

  return (
    <>
      <Button variant="ghost" size="sm" className="-ml-2 self-start" asChild>
        <Link href={privateRoutePath.admin.stores}><ArrowLeft /> Stores</Link>
      </Button>
      <PageHeader
        title={s.businessName}
        description={`${s.ownerName} · ${s.contactEmail}`}
        actions={
          <>
            <StatusBadge value={s.status} map={STORE_STATUS} className="h-7 px-3" />
            {reviewer && s.status === "PENDING_REVIEW" && (
              <ReviewDialog store={s} hasVerifiedPayout={finance ? payouts.data?.some((a) => a.status === "VERIFIED") : undefined} />
            )}
            {isAdmin && s.status === "SUSPENDED" && (
              <ReasonDialog trigger={<Button size="sm"><Play /> Reinstate</Button>} title={`Reinstate ${s.businessName}?`}
                description="Its products are back on the shop at once." confirmLabel="Reinstate" maxLength={1000}
                isPending={action.isPending} onSubmit={reason("reinstate")} />
            )}
            {isAdmin && s.status === "ACTIVE" && (
              <ReasonDialog trigger={<Button variant="outline" size="sm"><Ban /> Suspend</Button>} title={`Suspend ${s.businessName}?`}
                description="Its products disappear from the shop until you reinstate it. The store is told why." confirmLabel="Suspend"
                destructive maxLength={1000} isPending={action.isPending} onSubmit={reason("suspend")} />
            )}
            {isAdmin && (s.status === "ACTIVE" || s.status === "SUSPENDED") && (
              <ReasonDialog trigger={<Button variant="destructive" size="sm"><XCircle /> Close store</Button>} title={`Close ${s.businessName} for good?`}
                description="This ends the relationship permanently and cannot be undone." confirmLabel="Close store"
                destructive maxLength={1000} isPending={action.isPending} onSubmit={reason("terminate")} />
            )}
          </>
        }
      />
      {s.statusReason && s.status !== "ACTIVE" && (
        <p className="rounded-xl border bg-card px-4 py-3 text-sm"><span className="font-medium">Last reason: </span>{s.statusReason}</p>
      )}
      <BentoGrid>
        <BentoCard title="Application" colSpan={6} rowSpan={2}>
          <dl className="divide-y">
            <Row label="Business" value={s.businessName} />
            <Row label="Owner" value={s.ownerName} />
            <Row label="Email" value={s.contactEmail} />
            <Row label="Phone" value={s.contactPhone} />
            <Row label="Registration" value={s.registrationNumber} />
            <Row label="Tax number" value={s.taxNumber} />
            <Row label="Address" value={s.businessAddress} />
            <Row label="Pickup from" value={s.pickupAddress} />
            <Row label="Sells" value={s.categories.length ? <span className="flex flex-wrap gap-1">{s.categories.map((c) => <Badge key={c} variant="outline" className="rounded-full font-normal">{codeLabel(c)}</Badge>)}</span> : null} />
            <Row label="Submitted" value={s.submittedAt ? formatDateTime(s.submittedAt) : null} />
          </dl>
        </BentoCard>
        <BentoCard title="Shop page" description="What customers see" colSpan={6}>
          {s.store ? (
            <dl className="divide-y">
              <Row label="Shown as" value={s.store.displayName} />
              <Row label="About" value={s.store.description} />
              <Row label="Returns" value={s.store.returnPolicy} />
              <Row label="Support" value={[s.store.supportEmail, s.store.supportPhone].filter(Boolean).join(" · ")} />
              <Row label="Member since" value={s.store.memberSince ? formatDate(s.store.memberSince) : null} />
            </dl>
          ) : <p className="text-sm text-muted-foreground">The shop page appears once the store is approved.</p>}
        </BentoCard>
        {finance && (
          <BentoCard title="Payout accounts" description="Where the store's earnings are paid" colSpan={6}>
            <PayoutAccountsCard vendorId={vendorId} />
          </BentoCard>
        )}
        <BentoCard title="History" colSpan={12}>
          <ol className="space-y-2 text-sm">
            {history.data?.length === 0 && <li className="text-muted-foreground">No changes yet.</li>}
            {[...(history.data ?? [])].reverse().map((h, i) => (
              <li key={`${h.occurredAt}-${i}`} className="flex flex-wrap items-center gap-2">
                <span className="text-xs text-muted-foreground">{formatDateTime(h.occurredAt)}</span>
                <StatusBadge value={h.toStatus} map={STORE_STATUS} />
                {h.reason && <span className="text-muted-foreground">{h.reason}</span>}
              </li>
            ))}
          </ol>
        </BentoCard>
      </BentoGrid>
    </>
  );
}
