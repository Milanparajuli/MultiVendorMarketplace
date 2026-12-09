"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Truck } from "lucide-react";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import type { VendorOrder } from "@/lib/orders/order.types";
import { COST_BEARERS, FAILURE_REASONS, PROOF_TYPES } from "../_constants/order.constants";
import { type DeliveryForm, deliverySchema } from "../_schema/order.schema";
import { orderAPI } from "../_service/order.api";
import { useOrderAction } from "../_service/order.query";

const OUTCOMES = [{ value: "DELIVERED", label: "Delivered" }, { value: "FAILED", label: "Could not deliver" }];

export function DeliveryDialog({ orderId, part }: { orderId: string; part: VendorOrder }) {
  const [open, setOpen] = useState(false);
  const action = useOrderAction(orderId, orderAPI.delivery, (body: Record<string, unknown>) => ({ pathParams: { vendorOrderId: part.id }, body }));
  const form = useForm<DeliveryForm>({
    resolver: zodResolver(deliverySchema),
    defaultValues: { outcome: "DELIVERED", proofType: "", proofReference: "", failureReason: "", costBorneBy: "", notes: "" },
  });
  const outcome = useWatch({ control: form.control, name: "outcome" });
  const submit = form.handleSubmit((v) => {
    const delivered = v.outcome === "DELIVERED";
    action.mutate(
      {
        outcome: v.outcome,
        proofType: delivered ? v.proofType : null,
        proofReference: delivered ? v.proofReference : null,
        failureReason: delivered ? null : v.failureReason,
        costBorneBy: delivered ? null : v.costBorneBy,
        notes: v.notes || null,
      },
      { onSuccess: () => { setOpen(false); form.reset(); } },
    );
  });
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button size="sm"><Truck /> Record delivery</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Delivery of {part.orderNumber}</DialogTitle>
            <DialogDescription>From {part.vendorName}. Record what the courier reported.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="outcome" label="Outcome" options={OUTCOMES} />
            {outcome === "DELIVERED" ? (
              <>
                <FormSelectField control={form.control} name="proofType" label="Proof" options={PROOF_TYPES} />
                <FormTextField control={form.control} name="proofReference" label="Reference" placeholder="Consignment or confirmation number" />
              </>
            ) : (
              <div className="grid gap-5 sm:grid-cols-2">
                <FormSelectField control={form.control} name="failureReason" label="What went wrong" options={FAILURE_REASONS} />
                <FormSelectField control={form.control} name="costBorneBy" label="Who bears the cost" options={COST_BEARERS} />
              </div>
            )}
            <FormTextField control={form.control} name="notes" label="Notes (optional)" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={action.isPending}>{action.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
