"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { PROVINCES } from "@/lib/addresses/address";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { warehouseAPI, type Warehouse } from "../../../_service/warehouse.api";
import { useWarehouseAction } from "../../../_service/warehouse.query";

const text = (max: number) => z.string().trim().max(max, `At most ${max} characters`).regex(/^[^<>\p{Cc}]*$/u, "Remove < and > characters");
const schema = z.object({
  name: text(80).min(1, "Give it a name"),
  code: z.string().trim().regex(/^[A-Za-z0-9][A-Za-z0-9-]{0,19}$/, "Up to 20 letters, digits or dashes, e.g. KTM-1"),
  province: z.string(),
  district: text(60),
  city: text(60),
  area: text(150),
  phone: z.string().trim().regex(/^(\+?[0-9]{7,15})?$/, "Digits only, e.g. 9812345678"),
});
type Form = z.infer<typeof schema>;
const FIELDS = ["name", "code", "province", "district", "city", "area", "phone"] as const;

export function WarehouseDialog({ vendorId, warehouse, onClose }: { vendorId: string; warehouse?: Warehouse; onClose: () => void }) {
  const save = useWarehouseAction(vendorId, warehouse ? warehouseAPI.update : warehouseAPI.create, (body: Record<string, unknown>) => ({
    pathParams: warehouse ? { warehouseId: warehouse.id } : undefined, body,
  }));
  const form = useForm<Form>({
    resolver: zodResolver(schema),
    defaultValues: { name: warehouse?.name ?? "", code: warehouse?.code ?? "", province: warehouse?.province ?? "", district: warehouse?.district ?? "",
      city: warehouse?.city ?? "", area: warehouse?.area ?? "", phone: warehouse?.phone ?? "" },
  });
  const submit = form.handleSubmit((v) =>
    save.mutate(Object.fromEntries(Object.entries(v).map(([k, x]) => [k, x === "" ? null : x])), {
      onSuccess: onClose,
      onError: (e) => applyFieldErrors(e, form.setError, [...FIELDS]),
    }),
  );
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="sm:max-w-lg">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{warehouse ? `Edit ${warehouse.name}` : "Add a warehouse"}</DialogTitle>
            <DialogDescription>A warehouse, shop or pickup point where you keep stock.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-[2fr_1fr]">
              <FormTextField control={form.control} name="name" label="Name" placeholder="Pokhara shop" />
              <FormTextField control={form.control} name="code" label="Code" placeholder="PKR-1" />
            </div>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormSelectField control={form.control} name="province" label="Province (optional)" options={PROVINCES.map((p) => ({ value: p, label: p }))} />
              <FormTextField control={form.control} name="district" label="District (optional)" />
              <FormTextField control={form.control} name="city" label="City (optional)" />
              <FormTextField control={form.control} name="phone" label="Phone (optional)" type="tel" />
            </div>
            <FormTextField control={form.control} name="area" label="Street or area (optional)" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
