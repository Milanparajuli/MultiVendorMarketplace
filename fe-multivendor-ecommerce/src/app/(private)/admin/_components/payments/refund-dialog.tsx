"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Undo2 } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";

export interface RefundSource {
  id: string;
  label: string;
}

const schema = z.object({
  paymentId: z.string().min(1, "Choose the payment to refund"),
  amount: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter an amount").refine((v) => Number(v) > 0, "More than 0"),
  reason: z.string().trim().min(5, "At least 5 characters").max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
  providerReference: z.string().trim().min(1, "Required").max(100).regex(/^[A-Za-z0-9_./-]+$/, "Letters, digits and _ . / -"),
});
type RefundForm = z.infer<typeof schema>;

/** The money goes back outside the site (merchant portal, bank); this records it for a colleague to approve. */
export function RefundDialog({ sources, refundDue }: { sources: RefundSource[]; refundDue: number }) {
  const [open, setOpen] = useState(false);
  const [key, renewKey] = useIdempotencyKey();
  const request = usePaymentMutation(paymentAPI.requestRefund, (body: Record<string, unknown>) => ({ body, headers: { "Idempotency-Key": key } }));
  const form = useForm<RefundForm>({
    resolver: zodResolver(schema),
    defaultValues: { paymentId: sources[0]?.id ?? "", amount: refundDue > 0 ? String(refundDue) : "", reason: "", providerReference: "" },
  });
  const submit = form.handleSubmit((v) => request.mutate({ ...v, amount: Number(v.amount) }, { onSuccess: () => { setOpen(false); form.reset(); renewKey(); } }));
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="outline" size="sm" disabled={sources.length === 0}><Undo2 /> Refund</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Record a refund</DialogTitle>
            <DialogDescription>Send the money back first (merchant portal or bank), then record it here. A colleague approves it before it counts.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="paymentId" label="Refund against" options={sources.map((s) => ({ value: s.id, label: s.label }))} />
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="amount" label="Amount (Rs)" />
              <FormTextField control={form.control} name="providerReference" label="Refund reference" placeholder="From the portal or bank" />
            </div>
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={request.isPending}>{request.isPending ? "Saving…" : "Record refund"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
