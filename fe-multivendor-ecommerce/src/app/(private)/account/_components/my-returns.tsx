"use client";

import Link from "next/link";
import { ReturnCard } from "@/components/returns/return-card";
import { useReturnAction } from "@/components/returns/use-returns";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { type ReturnRow, returnAPI } from "@/lib/returns/returns";

/** The customer's return requests, with a withdraw button while the store has not answered. */
export function MyReturnList({ rows, showOrder }: { rows: ReturnRow[]; showOrder?: boolean }) {
  const cancel = useReturnAction(returnAPI.cancel, (returnId: string) => ({ pathParams: { returnId } }));
  return (
    <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
      {rows.map((r) => (
        <ReturnCard key={r.id} row={r}
          meta={<>
            {showOrder && <Link className="underline-offset-2 hover:underline" href={privateRoutePath.account.order(r.customerOrderId)}>{r.customerOrderNumber}</Link>}
            {showOrder && r.vendorName ? " · " : ""}{r.vendorName}
            {r.status === "APPROVED" ? " · Send the item back to the store as it tells you." : ""}
          </>}
          actions={r.status === "REQUESTED" && (
            <ConfirmDialog trigger={<Button variant="ghost" size="sm">Withdraw</Button>} title="Withdraw this return request?"
              description="You can ask again while the return window is open." confirmLabel="Withdraw" onConfirm={() => cancel.mutate(r.id)} />
          )} />
      ))}
    </ul>
  );
}
