"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Banknote } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { fromLocalInput, toLocalInput } from "@/lib/forms/datetime-local";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";

const schema = z.object({
  method: z.enum(["CASH_ON_DELIVERY", "BANK_TRANSFER", "QR"]),
  amount: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter an amount").refine((v) => Number(v) >= 1, "At least Rs 1"),
  reference: z.string().trim().regex(/^[A-Za-z0-9][A-Za-z0-9 _./#:-]{2,99}$/, "3–100 characters: letters, digits and _ . / # : -"),
  paidAt: z.string().min(1, "When was it paid?").refine((v) => new Date(v).getTime() <= Date.now() + 60_000, "Not in the future"),
  payerName: z.string().trim().max(100).regex(/^[^<>]*$/, "Remove < and > characters"),
  note: z.string().trim().max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
});
type RecordForm = z.infer<typeof schema>;

const METHODS = [
  { value: "CASH_ON_DELIVERY", label: "Cash collected on delivery" },
  { value: "BANK_TRANSFER", label: "Bank transfer" },
  { value: "QR", label: "QR payment" },
];

/** Staff record money that reached the marketplace outside the site; a colleague then verifies it. */
export function RecordPaymentDialog({ orderId, orderNumber, balanceDue }: { orderId: string; orderNumber: string; balanceDue: number }) {
  const [open, setOpen] = useState(false);
  const [key, renewKey] = useIdempotencyKey();
  const record = usePaymentMutation(paymentAPI.recordManual, (body: Record<string, unknown>) => ({ body, headers: { "Idempotency-Key": key } }));
  const form = useForm<RecordForm>({
    resolver: zodResolver(schema),
    defaultValues: { method: "CASH_ON_DELIVERY", amount: String(balanceDue || ""), reference: "", paidAt: toLocalInput(new Date().toISOString()), payerName: "", note: "" },
  });
  const submit = form.handleSubmit((v) =>
    record.mutate(
      { orderId, method: v.method, amount: Number(v.amount), reference: v.reference, paidAt: fromLocalInput(v.paidAt), payerName: v.payerName || null, proofUrl: null, note: v.note || null },
      { onSuccess: () => { setOpen(false); form.reset(); renewKey(); }, onError: (e) => applyFieldErrors(e, form.setError, ["amount", "reference", "paidAt", "payerName", "note"]) },
    ),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button variant="outline" size="sm"><Banknote /> Record payment</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Record a payment for {orderNumber}</DialogTitle>
            <DialogDescription>It waits for a colleague to verify it before it counts as paid.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="method" label="How" options={METHODS} />
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="amount" label="Amount (Rs)" />
              <FormTextField control={form.control} name="paidAt" label="Paid at" type="datetime-local" />
            </div>
            <FormTextField control={form.control} name="reference" label="Reference" placeholder="Receipt or transaction number" />
            <FormTextField control={form.control} name="payerName" label="Paid by (optional)" />
            <FormTextField control={form.control} name="note" label="Note (optional)" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={record.isPending}>{record.isPending ? "Saving…" : "Record"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
