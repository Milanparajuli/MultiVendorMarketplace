"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Field, FieldGroup, FieldLabel } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type Variant, variantSchema } from "../_schema/product.schema";
import { sellerProductAPI } from "../_service/product.api";
import { useProductAction } from "../_service/product.query";

const formSchema = variantSchema.extend({ active: z.boolean() });
type Form = z.infer<typeof formSchema>;

/** Add a variant (an approved product goes back to review) or change one's name, price and availability (no review). */
export function VariantDialog({ vendorId, productId, variant, approved, onClose }: { vendorId: string; productId: string; variant?: Variant; approved: boolean; onClose: () => void }) {
  const add = useProductAction(vendorId, productId, sellerProductAPI.addVariant, (v: Form) => ({ body: { sku: v.sku, name: v.name, price: Number(v.price) } }));
  const update = useProductAction(vendorId, productId, sellerProductAPI.updateVariant, (v: Form) => ({
    pathParams: { variantId: variant?.id ?? "" },
    body: { name: v.name, price: Number(v.price), active: v.active },
  }));
  const mutation = variant ? update : add;
  const form = useForm<Form>({
    resolver: zodResolver(formSchema),
    defaultValues: { sku: variant?.sku ?? "", name: variant?.name ?? "", price: variant ? String(variant.price) : "", active: variant?.active ?? true },
  });
  const submit = form.handleSubmit((v) => mutation.mutate(v, { onSuccess: onClose, onError: (e) => applyFieldErrors(e, form.setError, ["sku", "name", "price"]) }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{variant ? `Change ${variant.sku}` : "Add a variant"}</DialogTitle>
            <DialogDescription>
              {variant ? "Takes effect at once, without review." : approved ? "The product goes back to review and is off sale until approved again." : "Add stock for it on the Stock page."}
            </DialogDescription>
          </DialogHeader>
          <FieldGroup>
            {!variant && <FormTextField control={form.control} name="sku" label="SKU" />}
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="name" label="Name" />
              <FormTextField control={form.control} name="price" label="Price (Rs)" />
            </div>
            {variant && (
              <Controller control={form.control} name="active" render={({ field }) => (
                <Field orientation="horizontal">
                  <Switch id="variant-active" checked={field.value} onCheckedChange={field.onChange} />
                  <FieldLabel htmlFor="variant-active">{field.value ? "On sale" : "Not sold"}</FieldLabel>
                </Field>
              )} />
            )}
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
