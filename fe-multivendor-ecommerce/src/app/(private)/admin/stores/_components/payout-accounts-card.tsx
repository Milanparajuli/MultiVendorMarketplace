"use client";

import { Check, Eye, EyeOff, X } from "lucide-react";
import { useEffect, useState } from "react";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { formatDate } from "@/lib/utils";
import { PAYOUT_METHOD, PAYOUT_STATUS } from "../_constants/store.constants";
import type { PayoutAccount } from "../_schema/store.schema";
import { usePayoutAccounts, usePayoutAction, useRevealPayout } from "../_service/store.query";

/** The full number shows for 30 seconds, then hides again. */
function AccountNumber({ vendorId, account }: { vendorId: string; account: PayoutAccount }) {
  const reveal = useRevealPayout(vendorId);
  const [full, setFull] = useState<string | null>(null);
  useEffect(() => {
    if (!full) return;
    const timer = setTimeout(() => setFull(null), 30_000);
    return () => clearTimeout(timer);
  }, [full]);
  return (
    <span className="inline-flex items-center gap-1 font-mono">
      {full ?? account.accountNumber}
      <Button
        variant="ghost" size="icon-xs" aria-label={full ? "Hide number" : "Show full number"} disabled={reveal.isPending}
        onClick={() => (full ? setFull(null) : reveal.mutate(account.id, { onSuccess: (res) => setFull(res.data.accountNumber) }))}
      >
        {full ? <EyeOff /> : <Eye />}
      </Button>
    </span>
  );
}

export function PayoutAccountsCard({ vendorId }: { vendorId: string }) {
  const accounts = usePayoutAccounts(vendorId, true);
  const act = usePayoutAction(vendorId);
  if (accounts.isLoading) return <Skeleton className="h-24" />;
  if (!accounts.data?.length) return <p className="text-sm text-muted-foreground">The store has not added a payout account yet.</p>;
  return (
    <ul className="divide-y">
      {accounts.data.map((a) => (
        <li key={a.id} className="flex flex-col gap-2 py-3 first:pt-0 last:pb-0 sm:flex-row sm:items-center sm:justify-between">
          <div className="space-y-0.5 text-sm">
            <div className="flex items-center gap-2">
              <p className="font-medium">{PAYOUT_METHOD[a.method]}</p>
              <StatusBadge value={a.status} map={PAYOUT_STATUS} />
            </div>
            <p>{a.accountName} · <AccountNumber vendorId={vendorId} account={a} /></p>
            {a.bankName && <p className="text-xs text-muted-foreground">{a.bankName}{a.bankBranch ? `, ${a.bankBranch}` : ""}</p>}
            {a.rejectionReason && <p className="text-xs text-destructive">{a.rejectionReason}</p>}
            <p className="text-xs text-muted-foreground">Added {formatDate(a.createdAt)}</p>
          </div>
          {a.status === "PENDING_VERIFICATION" && (
            <div className="flex gap-1">
              <ReasonDialog
                trigger={<Button variant="outline" size="sm"><X /> Reject</Button>}
                title="Reject this payout account?"
                description="The store is told why and can add another."
                confirmLabel="Reject"
                destructive
                maxLength={1000}
                placeholder="Shown to the store"
                isPending={act.isPending}
                onSubmit={(reason) => act.mutateAsync({ action: "rejectPayout", accountId: a.id, reason })}
              />
              <Button size="sm" disabled={act.isPending} onClick={() => act.mutate({ action: "verifyPayout", accountId: a.id })}><Check /> Verify</Button>
            </div>
          )}
        </li>
      ))}
    </ul>
  );
}
