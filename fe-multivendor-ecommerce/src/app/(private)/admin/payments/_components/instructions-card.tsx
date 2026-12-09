"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import type { ManualMethod, PaymentInstructions } from "../../_schema/payment.schema";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";
import { type InstructionsForm, instructionsFormSchema } from "../_schema/payment-settings.schema";

const COPY: Record<ManualMethod, { title: string; help: string; name: string }> = {
  BANK_TRANSFER: { title: "Bank transfer", help: "Customers transfer to this account and report the reference; finance checks it against the statement.", name: "Account name" },
  QR: { title: "QR payment", help: "Customers scan this QR (Fonepay or bank QR) in their app and report the trace id.", name: "Account name on the QR" },
  CASH_ON_DELIVERY: { title: "Cash on delivery", help: "Customers pay the courier. Staff record the cash when it reaches you.", name: "Collected on behalf of" },
};

const blank = (v: string | null | undefined) => v ?? "";
const orNull = (v: string) => v || null;

/** Where customers send money for one method, as shown at checkout. */
export function InstructionsCard({ method, current }: { method: ManualMethod; current?: PaymentInstructions }) {
  const [editing, setEditing] = useState(false);
  const copy = COPY[method];
  const save = usePaymentMutation(paymentAPI.saveInstructions, (v: InstructionsForm) => ({
    pathParams: { method },
    body: { accountName: v.accountName, bankName: orNull(v.bankName), accountNumber: orNull(v.accountNumber), branch: orNull(v.branch), qrImageUrl: orNull(v.qrImageUrl), note: orNull(v.note) },
  }));
  const remove = usePaymentMutation(paymentAPI.removeInstructions, () => ({ pathParams: { method } }));
  const form = useForm<InstructionsForm>({
    resolver: zodResolver(instructionsFormSchema),
    values: {
      method,
      accountName: blank(current?.accountName),
      bankName: blank(current?.bankName),
      accountNumber: blank(current?.accountNumber),
      branch: blank(current?.branch),
      qrImageUrl: blank(current?.qrImageUrl),
      note: blank(current?.note),
    },
  });
  const submit = form.handleSubmit((v) =>
    save.mutate(v, { onSuccess: () => setEditing(false), onError: (e) => applyFieldErrors(e, form.setError, ["accountName", "bankName", "accountNumber", "branch", "qrImageUrl", "note"]) }),
  );
  return (
    <section className="space-y-4 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex flex-wrap items-start justify-between gap-2">
        <div className="max-w-prose">
          <p className="font-medium">{copy.title}</p>
          <p className="text-xs text-muted-foreground">{current ? copy.help : "Not offered. Fill in the details to offer it at checkout."}</p>
        </div>
        {!editing && (
          <div className="flex gap-1">
            <Button size="sm" variant="outline" onClick={() => setEditing(true)}>{current ? "Edit" : "Set up"}</Button>
            {current && (
              <ConfirmDialog trigger={<Button size="sm" variant="ghost">Turn off</Button>} title={`Stop offering ${copy.title.toLowerCase()}?`}
                description="Customers can no longer choose it at checkout." confirmLabel="Turn off" destructive onConfirm={() => remove.mutate(undefined)} />
            )}
          </div>
        )}
      </header>
      {current && !editing && (
        <dl className="grid gap-x-6 gap-y-1 text-sm sm:grid-cols-2">
          <div><dt className="text-xs text-muted-foreground">{copy.name}</dt><dd>{current.accountName}</dd></div>
          {current.bankName && <div><dt className="text-xs text-muted-foreground">Bank</dt><dd>{current.bankName}{current.branch ? `, ${current.branch}` : ""}</dd></div>}
          {current.accountNumber && <div><dt className="text-xs text-muted-foreground">Account number</dt><dd className="font-mono">{current.accountNumber}</dd></div>}
          {current.qrImageUrl && (
            <div>
              <dt className="text-xs text-muted-foreground">QR</dt>
              {/* eslint-disable-next-line @next/next/no-img-element -- an admin-supplied https image on another host */}
              <dd><img src={current.qrImageUrl} alt="Payment QR" referrerPolicy="no-referrer" className="mt-1 size-28 rounded-lg border object-contain" /></dd>
            </div>
          )}
          {current.note && <div className="sm:col-span-2"><dt className="text-xs text-muted-foreground">Note to customers</dt><dd>{current.note}</dd></div>}
        </dl>
      )}
      {editing && (
        <form onSubmit={submit} noValidate className="grid gap-4 border-t pt-4">
          <FieldGroup>
            <FormTextField control={form.control} name="accountName" label={copy.name} />
            {method === "BANK_TRANSFER" && (
              <div className="grid gap-5 sm:grid-cols-2">
                <FormTextField control={form.control} name="bankName" label="Bank" />
                <FormTextField control={form.control} name="branch" label="Branch (optional)" />
                <FormTextField control={form.control} name="accountNumber" label="Account number" />
              </div>
            )}
            {method === "QR" && <FormTextField control={form.control} name="qrImageUrl" label="QR image link" placeholder="https://…" description="Upload the QR image somewhere public and paste its https link." />}
            <FormTextField control={form.control} name="note" label="Note to customers (optional)" multiline />
          </FieldGroup>
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={() => { setEditing(false); form.reset(); }}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save"}</Button>
          </div>
        </form>
      )}
    </section>
  );
}
