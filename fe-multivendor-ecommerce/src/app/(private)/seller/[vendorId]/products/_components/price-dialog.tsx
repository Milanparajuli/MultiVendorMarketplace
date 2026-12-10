"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type Product, priceSchema } from "../_schema/product.schema";
import { sellerProductAPI } from "../_service/product.api";
import { useProductAction } from "../_service/product.query";

const formSchema = z.object({ price: priceSchema });
type Form = z.infer<typeof formSchema>;

/** A simple product's price: takes effect at once, without review. */
export function PriceDialog({ vendorId, product, onClose }: { vendorId: string; product: Product; onClose: () => void }) {
  const save = useProductAction(vendorId, product.id, sellerProductAPI.setPrice, (v: Form) => ({ body: { price: Number(v.price) } }));
  const form = useForm<Form>({ resolver: zodResolver(formSchema), defaultValues: { price: product.price == null ? "" : String(product.price) } });
  const submit = form.handleSubmit((v) => save.mutate(v, { onSuccess: onClose, onError: (e) => applyFieldErrors(e, form.setError, ["price"]) }));
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Change the price</DialogTitle>
            <DialogDescription>Takes effect at once, without review. Orders already placed keep their price.</DialogDescription>
          </DialogHeader>
          <FieldGroup><FormTextField control={form.control} name="price" label="Price (Rs)" /></FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save price"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
