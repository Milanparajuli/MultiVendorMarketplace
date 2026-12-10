"use client";

import { PackageCheck } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import type { ReturnRow } from "@/lib/returns/returns";
import { formatCurrency } from "@/lib/utils";

/** The returned units arrived: put them back on sale, or record them as damaged. */
export function ReceivedDialog({ row, isPending, onReceived }: { row: ReturnRow; isPending: boolean; onReceived: (resaleable: boolean) => Promise<unknown> }) {
  const [open, setOpen] = useState(false);
  const pick = (resaleable: boolean) => void onReceived(resaleable).then(() => setOpen(false), () => undefined);
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button size="sm"><PackageCheck /> Received</Button></DialogTrigger>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{row.quantity} × {row.productTitle} arrived?</DialogTitle>
          <DialogDescription>
            The customer is then owed {formatCurrency(row.refundAmount)}, which the marketplace refunds. Check the units first: can they be sold again?
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" disabled={isPending} onClick={() => pick(false)}>Damaged, do not sell</Button>
          <Button disabled={isPending} onClick={() => pick(true)}>Back on sale</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
