"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Undo2 } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { useReturnAction } from "@/components/returns/use-returns";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import type { OrderItem } from "@/lib/orders/order.types";
import { RETURN_REASON, type ReturnReason, returnAPI } from "@/lib/returns/returns";
import { formatDate } from "@/lib/utils";

const schema = z.object({
  quantity: z.string().min(1, "How many?"),
  reason: z.string().min(1, "Choose a reason"),
  details: z.string().trim().max(1000, "At most 1000 characters").regex(/^[^<>]*$/, "Remove < and > characters"),
});
type Form = z.infer<typeof schema>;

/** Ask to return units of a delivered item. The store answers; once it has the units back, the refund is due. */
export function ReturnDialog({ vendorOrderId, item, left }: { vendorOrderId: string; item: OrderItem; left: number }) {
  const [open, setOpen] = useState(false);
  const request = useReturnAction(returnAPI.request, (v: Form) => ({
    body: { vendorOrderId, variantId: item.variantId, quantity: Number(v.quantity), reason: v.reason as ReturnReason, details: v.details || null },
  }));
  const form = useForm<Form>({ resolver: zodResolver(schema), defaultValues: { quantity: String(left), reason: "", details: "" } });
  const submit = form.handleSubmit((v) =>
    request.mutate(v, { onSuccess: () => { setOpen(false); form.reset(); }, onError: (e) => applyFieldErrors(e, form.setError, ["quantity", "reason", "details"]) }),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="ghost" size="sm"><Undo2 /> Return</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Return {item.productTitle}</DialogTitle>
            <DialogDescription>
              The store replies to your request. Once it has the item back, the amount you paid for it is refunded.
              {item.returnWindowEndsAt ? ` You can ask until ${formatDate(item.returnWindowEndsAt)}.` : ""}
            </DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="quantity" label="Units"
              options={Array.from({ length: left }, (_, i) => ({ value: String(i + 1), label: String(i + 1) }))} />
            <FormSelectField control={form.control} name="reason" label="Why?" placeholder="Choose…"
              options={Object.entries(RETURN_REASON).map(([value, label]) => ({ value, label }))} />
            <FormTextField control={form.control} name="details" label="Details (optional)" multiline placeholder="What is wrong with it?" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={request.isPending}>{request.isPending ? "Sending…" : "Ask to return"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
