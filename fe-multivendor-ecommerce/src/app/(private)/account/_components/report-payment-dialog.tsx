"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { fromLocalInput, toLocalInput } from "@/lib/forms/datetime-local";
import { useIdempotencyKey } from "@/hooks/use-idempotency-key";
import { useReportPayment } from "../_service/customer-payment.query";

const schema = z.object({
  amount: z.string().trim().regex(/^\d+(\.\d{1,2})?$/, "Enter the amount you paid").refine((v) => Number(v) >= 1, "At least Rs 1"),
  reference: z.string().trim().regex(/^[A-Za-z0-9][A-Za-z0-9 _./#:-]{2,99}$/, "The transaction reference or trace id from your bank or app"),
  paidAt: z.string().min(1, "When did you pay?").refine((v) => new Date(v).getTime() <= Date.now() + 60_000, "Not in the future"),
  payerName: z.string().trim().max(100).regex(/^[^<>]*$/, "Remove < and > characters"),
  proofUrl: z.string().trim().max(500).regex(/^(https:\/\/[^\s<>"]{4,490})?$/, "An https:// link to a screenshot, or leave empty"),
  note: z.string().trim().max(300).regex(/^[^<>]*$/, "Remove < and > characters"),
});
type ReportForm = z.infer<typeof schema>;

/** After paying by transfer or QR, the customer tells finance what to look for on the statement. */
export function ReportPaymentDialog({ orderId, method, amount }: { orderId: string; method: "BANK_TRANSFER" | "QR"; amount: number }) {
  const [open, setOpen] = useState(false);
  const report = useReportPayment(orderId);
  const [key, renewKey] = useIdempotencyKey();
  const form = useForm<ReportForm>({
    resolver: zodResolver(schema),
    defaultValues: { amount: String(amount), reference: "", paidAt: toLocalInput(new Date().toISOString()), payerName: "", proofUrl: "", note: "" },
  });
  const submit = form.handleSubmit((v) =>
    report.mutate(
      { key, body: { orderId, method, amount: Number(v.amount), reference: v.reference, paidAt: fromLocalInput(v.paidAt), payerName: v.payerName || null, proofUrl: v.proofUrl || null, note: v.note || null } },
      { onSuccess: () => { setOpen(false); form.reset(); renewKey(); }, onError: (e) => applyFieldErrors(e, form.setError, ["amount", "reference", "paidAt", "payerName", "proofUrl", "note"]) },
    ),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button>I have paid</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Tell us about your payment</DialogTitle>
            <DialogDescription>We check it against our statement; once it is confirmed the stores can ship.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="amount" label="Amount paid (Rs)" />
              <FormTextField control={form.control} name="paidAt" label="Paid at" type="datetime-local" />
            </div>
            <FormTextField control={form.control} name="reference" label={method === "QR" ? "Trace id" : "Transaction reference"} />
            <FormTextField control={form.control} name="payerName" label="Paid from (name on the account, optional)" />
            <FormTextField control={form.control} name="proofUrl" label="Screenshot link (optional)" placeholder="https://…" />
            <FormTextField control={form.control} name="note" label="Note (optional)" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={report.isPending}>{report.isPending ? "Sending…" : "Send"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
