"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { formatDateTime } from "@/lib/utils";
import type { ProviderCredential } from "../../_schema/payment.schema";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";
import { type ProviderForm, providerFormSchema } from "../_schema/payment-settings.schema";

const ENVIRONMENTS = [{ value: "TEST", label: "Test (sandbox)" }, { value: "LIVE", label: "Live" }];
const NAME = { ESEWA: "eSewa", KHALTI: "Khalti" } as const;

/** One provider's merchant account. The secret is write-only: only its last characters come back. */
export function ProviderCard({ provider, versions }: { provider: "ESEWA" | "KHALTI"; versions: ProviderCredential[] }) {
  const active = versions.find((v) => v.active);
  const [editing, setEditing] = useState(false);
  const save = usePaymentMutation(paymentAPI.saveProvider, (v: ProviderForm) => ({
    pathParams: { provider },
    body: { environment: v.environment, merchantCode: provider === "ESEWA" ? v.merchantCode : null, secretKey: v.secretKey },
  }));
  const remove = usePaymentMutation(paymentAPI.removeProvider, () => ({ pathParams: { provider } }));
  const form = useForm<ProviderForm>({
    resolver: zodResolver(providerFormSchema),
    defaultValues: { provider, environment: active?.environment ?? "TEST", merchantCode: active?.merchantCode ?? "", secretKey: "" },
  });
  const submit = form.handleSubmit((v) =>
    save.mutate(v, {
      onSuccess: () => { setEditing(false); form.reset({ ...v, secretKey: "" }); },
      onError: (e) => applyFieldErrors(e, form.setError, ["merchantCode", "secretKey"]),
    }),
  );
  return (
    <section className="space-y-4 rounded-2xl border bg-card p-5 shadow-sm">
      <header className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <p className="font-medium">{NAME[provider]}</p>
          <p className="text-xs text-muted-foreground">
            {active ? `Version ${active.version}, saved ${formatDateTime(active.createdAt)} · secret ends in ${active.secretHint}` : "Not set up: customers cannot pay with it."}
          </p>
        </div>
        <div className="flex items-center gap-2">
          {active && <Badge variant={active.environment === "LIVE" ? "default" : "secondary"}>{active.environment === "LIVE" ? "Live" : "Test"}</Badge>}
          {!editing && <Button size="sm" variant="outline" onClick={() => setEditing(true)}>{active ? "Replace keys" : "Set up"}</Button>}
          {active && !editing && (
            <ConfirmDialog trigger={<Button size="sm" variant="ghost">Turn off</Button>} title={`Stop offering ${NAME[provider]}?`}
              description="Customers can no longer choose it at checkout. Payments already started still finish." confirmLabel="Turn off" destructive
              onConfirm={() => remove.mutate(undefined)} />
          )}
        </div>
      </header>
      {editing && (
        <form onSubmit={submit} noValidate className="grid gap-4 border-t pt-4">
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormSelectField control={form.control} name="environment" label="Environment" options={ENVIRONMENTS} />
              {provider === "ESEWA" && <FormTextField control={form.control} name="merchantCode" label="Product code" />}
            </div>
            <FormTextField control={form.control} name="secretKey" label="Secret key" type="password" autoComplete="off"
              description="Stored encrypted. It is never shown again; to change it, save a new one." />
          </FieldGroup>
          <div className="flex justify-end gap-2">
            <Button type="button" variant="ghost" onClick={() => { setEditing(false); form.reset(); }}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save keys"}</Button>
          </div>
        </form>
      )}
    </section>
  );
}
