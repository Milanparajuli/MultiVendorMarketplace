"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Check } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { formatCurrency } from "@/lib/utils";
import { MANUAL_METHOD_LABEL } from "../../_constants/payment.constants";
import type { ManualPayment } from "../../_schema/payment.schema";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";

const schema = z.object({
  amount: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter the amount that arrived").refine((v) => Number(v) > 0, "More than 0"),
  note: z.string().trim().max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
});

/** Credit what actually arrived, which may differ from what the customer reported. */
export function VerifyManualDialog({ payment }: { payment: ManualPayment }) {
  const [open, setOpen] = useState(false);
  const verify = usePaymentMutation(paymentAPI.verifyManual, (v: { amount: number; note: string | null }) => ({ pathParams: { id: payment.id }, body: v }));
  const form = useForm<z.infer<typeof schema>>({ resolver: zodResolver(schema), defaultValues: { amount: String(payment.claimedAmount), note: "" } });
  const submit = form.handleSubmit((v) => verify.mutate({ amount: Number(v.amount), note: v.note || null }, { onSuccess: () => setOpen(false) }));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button size="sm"><Check /> Verify</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Verify {MANUAL_METHOD_LABEL[payment.method]?.toLowerCase()} for {payment.orderNumber}</DialogTitle>
            <DialogDescription>
              Reported: {formatCurrency(payment.claimedAmount)}, reference {payment.reference}. Check your statement and credit what arrived.
              Someone other than whoever recorded it must verify it.
            </DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="amount" label="Amount that arrived (Rs)" />
            <FormTextField control={form.control} name="note" label="Note (optional)" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={verify.isPending}>{verify.isPending ? "Saving…" : "Credit payment"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
