"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm, useWatch } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { type MovementForm, movementSchema, type StockItem } from "../_schema/inventory.schema";
import { inventoryAPI } from "../_service/inventory.api";
import { useStockAction } from "../_service/inventory.query";
import { useWarehouses } from "../../../_service/warehouse.query";

const TYPES = [
  { value: "RESTOCK", label: "Received new stock" },
  { value: "COUNT", label: "Counted the shelf" },
  { value: "DAMAGE", label: "Damaged units" },
  { value: "ADJUSTMENT", label: "Correct by a number" },
];

const QUANTITY: Record<MovementForm["type"], { label: string; help: string }> = {
  RESTOCK: { label: "Units received", help: "Added to what you have." },
  COUNT: { label: "Units on the shelf", help: "Replaces what the system thinks you have." },
  DAMAGE: { label: "Units damaged", help: "Moved out of sellable stock." },
  ADJUSTMENT: { label: "Change", help: "Positive adds, negative removes, e.g. -2." },
};

export function MovementDialog({ vendorId, item, onClose }: { vendorId: string; item: StockItem; onClose: () => void }) {
  const move = useStockAction(vendorId, item.variantId, inventoryAPI.addMovement, (v: MovementForm) => ({ type: v.type, quantity: Number(v.quantity), reason: v.reason || null, warehouseId: v.warehouseId || null }));
  const warehouses = useWarehouses(vendorId);
  const open = warehouses.data?.filter((w) => w.active) ?? [];
  const main = open.find((w) => w.main);
  const form = useForm<MovementForm>({ resolver: zodResolver(movementSchema), values: { type: "RESTOCK", quantity: "", reason: "", warehouseId: main?.id ?? "" }, resetOptions: { keepDirtyValues: true } });
  const type = useWatch({ control: form.control, name: "type" });
  const submit = form.handleSubmit((v) => move.mutate(v, { onSuccess: onClose }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Stock of {item.sku}</DialogTitle>
            <DialogDescription>{item.physical} on hand, {item.reserved} held for orders, {item.available} free to sell.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="type" label="What happened" options={TYPES} />
            {open.length > 1 && (
              <FormSelectField control={form.control} name="warehouseId" label="Warehouse"
                description={type === "COUNT" ? "The count replaces what this warehouse holds." : undefined}
                options={open.map((w) => ({ value: w.id, label: `${w.name}${w.main ? " (main)" : ""}` }))} />
            )}
            <FormTextField control={form.control} name="quantity" label={QUANTITY[type].label} description={QUANTITY[type].help} />
            <FormTextField control={form.control} name="reason" label={type === "RESTOCK" ? "Note (optional)" : "Reason"} placeholder={type === "RESTOCK" ? "Supplier invoice no." : undefined} />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={move.isPending}>{move.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
