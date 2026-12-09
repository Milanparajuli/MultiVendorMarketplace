"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type StockItem, type TransferForm, transferSchema } from "../_schema/inventory.schema";
import { inventoryAPI } from "../_service/inventory.api";
import { useHoldings, useStockAction } from "../_service/inventory.query";
import { useWarehouses } from "../../../_service/warehouse.query";

/** Move units of one variant between two warehouses; what can be sold stays the same. */
export function TransferDialog({ vendorId, item, onClose }: { vendorId: string; item: StockItem; onClose: () => void }) {
  const warehouses = useWarehouses(vendorId);
  const holdings = useHoldings(vendorId, item.variantId);
  const transfer = useStockAction(vendorId, item.variantId, inventoryAPI.transfer, (v: TransferForm) => ({
    fromWarehouseId: v.fromWarehouseId, toWarehouseId: v.toWarehouseId, quantity: Number(v.quantity), reason: v.reason || null,
  }));
  const form = useForm<TransferForm>({ resolver: zodResolver(transferSchema), defaultValues: { fromWarehouseId: "", toWarehouseId: "", quantity: "", reason: "" } });
  const held = new Map(holdings.data?.map((h) => [h.warehouseId, h.physical]));
  const from = (holdings.data ?? []).filter((h) => h.active && h.physical > 0);
  const to = (warehouses.data ?? []).filter((w) => w.active);
  const submit = form.handleSubmit((v) => transfer.mutate(v, { onSuccess: onClose, onError: (e) => applyFieldErrors(e, form.setError, ["quantity", "reason"]) }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Move {item.sku}</DialogTitle>
            <DialogDescription>Between your warehouses. What customers can buy does not change.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormSelectField control={form.control} name="fromWarehouseId" label="From" placeholder={from.length ? "Choose…" : "No units anywhere"}
                options={from.map((h) => ({ value: h.warehouseId, label: `${h.name} (${h.physical})` }))} />
              <FormSelectField control={form.control} name="toWarehouseId" label="To"
                options={to.map((w) => ({ value: w.id, label: `${w.name} (${held.get(w.id) ?? 0})` }))} />
            </div>
            <FormTextField control={form.control} name="quantity" label="Units" />
            <FormTextField control={form.control} name="reason" label="Note (optional)" placeholder="e.g. for the Dashain rush" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={transfer.isPending}>{transfer.isPending ? "Moving…" : "Move"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
