"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Plus } from "lucide-react";
import { useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { z } from "zod";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { PAYOUT_METHOD, PAYOUT_STATUS } from "@/components/shared/payout";
import { StatusBadge } from "@/components/shared/status-badge";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { singleLine } from "@/lib/forms/validators";
import { formatDate } from "@/lib/utils";
import { useAddPayoutAccount, usePayoutAccounts } from "../../../_service/payout.query";

const schema = z
  .object({
    method: z.enum(["BANK_TRANSFER", "ESEWA", "KHALTI"]),
    accountName: singleLine(150),
    accountNumber: z.string().trim(),
    bankName: singleLine(150, false),
    bankBranch: singleLine(150, false),
  })
  .superRefine((v, ctx) => {
    const bank = v.method === "BANK_TRANSFER";
    if (bank ? !/^[A-Za-z0-9]{6,30}$/.test(v.accountNumber) : !/^9[0-9]{9}$/.test(v.accountNumber)) {
      ctx.addIssue({ code: "custom", path: ["accountNumber"], message: bank ? "6 to 30 letters or digits, no spaces" : "The wallet's 10-digit mobile number, e.g. 9812345678" });
    }
    if (bank && !v.bankName) ctx.addIssue({ code: "custom", path: ["bankName"], message: "Required for bank accounts" });
  });
type PayoutForm = z.infer<typeof schema>;
const METHODS = Object.entries(PAYOUT_METHOD).map(([value, label]) => ({ value, label }));

function AddAccountDialog({ vendorId }: { vendorId: string }) {
  const [open, setOpen] = useState(false);
  const add = useAddPayoutAccount(vendorId);
  const form = useForm<PayoutForm>({ resolver: zodResolver(schema), defaultValues: { method: "BANK_TRANSFER", accountName: "", accountNumber: "", bankName: "", bankBranch: "" } });
  const method = useWatch({ control: form.control, name: "method" });
  const submit = form.handleSubmit((v) => {
    const bank = v.method === "BANK_TRANSFER";
    add.mutate(
      { method: v.method, accountName: v.accountName, accountNumber: v.accountNumber, bankName: bank ? v.bankName : null, bankBranch: bank ? v.bankBranch || null : null },
      { onSuccess: () => { setOpen(false); form.reset(); }, onError: (e) => applyFieldErrors(e, form.setError, ["accountName", "accountNumber", "bankName", "bankBranch"]) },
    );
  });
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button><Plus /> Add account</Button></DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Add a payout account</DialogTitle>
            <DialogDescription>Finance checks it before paying into it. The number is stored encrypted.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField control={form.control} name="method" label="Type" options={METHODS} />
            <FormTextField control={form.control} name="accountName" label="Account holder's name" description="Exactly as the bank or wallet has it" />
            <FormTextField control={form.control} name="accountNumber" label={method === "BANK_TRANSFER" ? "Account number" : "Wallet mobile number"} autoComplete="off" />
            {method === "BANK_TRANSFER" && (
              <div className="grid gap-5 sm:grid-cols-2">
                <FormTextField control={form.control} name="bankName" label="Bank" />
                <FormTextField control={form.control} name="bankBranch" label="Branch (optional)" />
              </div>
            )}
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={add.isPending}>{add.isPending ? "Saving…" : "Add account"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

export function PayoutsView({ vendorId }: { vendorId: string }) {
  const accounts = usePayoutAccounts(vendorId);
  return (
    <>
      <PageHeader title="Payout accounts" description="Where the marketplace pays your earnings. A store needs one verified account to open." actions={<AddAccountDialog vendorId={vendorId} />} />
      {accounts.isLoading && <PageSkeleton />}
      {accounts.data?.length === 0 && <EmptyState title="No payout account yet" description="Add a bank account or wallet." />}
      <ul className="grid gap-3">
        {accounts.data?.map((a) => (
          <li key={a.id} className="flex flex-col gap-2 rounded-2xl border bg-card p-4 shadow-sm sm:flex-row sm:items-center sm:justify-between">
            <div className="min-w-0">
              <p className="font-medium">{PAYOUT_METHOD[a.method]} · <span className="font-mono">{a.accountNumber}</span></p>
              <p className="text-xs text-muted-foreground">{a.accountName}{a.bankName ? ` · ${a.bankName}${a.bankBranch ? `, ${a.bankBranch}` : ""}` : ""} · added {formatDate(a.createdAt)}</p>
              {a.rejectionReason && <p className="mt-1 text-sm text-destructive">{a.rejectionReason}</p>}
            </div>
            <StatusBadge value={a.status} map={PAYOUT_STATUS} />
          </li>
        ))}
      </ul>
    </>
  );
}
