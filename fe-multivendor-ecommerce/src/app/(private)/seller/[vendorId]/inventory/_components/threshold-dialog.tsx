"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import type { StockItem } from "../_schema/inventory.schema";
import { inventoryAPI } from "../_service/inventory.api";
import { useStockAction } from "../_service/inventory.query";

const schema = z.object({ threshold: z.string().trim().regex(/^\d{1,6}$/, "0 or more").refine((v) => Number(v) <= 100_000, "At most 100,000") });

export function ThresholdDialog({ vendorId, item, onClose }: { vendorId: string; item: StockItem; onClose: () => void }) {
  const save = useStockAction(vendorId, item.variantId, inventoryAPI.setThreshold, (v: z.infer<typeof schema>) => ({ threshold: Number(v.threshold) }));
  const form = useForm<z.infer<typeof schema>>({ resolver: zodResolver(schema), defaultValues: { threshold: String(item.lowStockThreshold) } });
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={form.handleSubmit((v) => save.mutate(v, { onSuccess: onClose }))} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Low-stock alert for {item.sku}</DialogTitle>
            <DialogDescription>Flag it as low when units free to sell drop to this number or below.</DialogDescription>
          </DialogHeader>
          <FieldGroup><FormTextField control={form.control} name="threshold" label="Alert at" /></FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
