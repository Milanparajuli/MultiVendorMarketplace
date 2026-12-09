"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { Controller, useForm } from "react-hook-form";
import { z } from "zod";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { Field, FieldDescription, FieldError, FieldGroup, FieldLabel } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { SettingValueInput } from "../../_components/setting-value-input";
import { type DurationUnit, fromDraft, type SettingMeta, toDraft } from "../../_schema/setting-value";
import { expiryField, reasonField, type Tenant } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useTenantMutation } from "../_service/marketplace.query";

export type OverrideTarget =
  | { kind: "FEATURE"; name: string; label: string; enabled: boolean }
  | { kind: "LIMIT"; name: string; label: string; limit: number | null }
  | { kind: "SETTING"; name: string; label: string; meta: SettingMeta; value: string };

const schema = z.object({
  enabled: z.boolean(),
  limit: z.string().trim().regex(/^\d*$/, "Enter a whole number, or leave empty for unlimited"),
  amount: z.string(),
  unit: z.enum(["M", "H", "D"]),
  reason: reasonField,
  expiresAt: expiryField,
});
type OverrideForm = z.infer<typeof schema>;

type Request = { pathParams: Record<string, string>; body: Record<string, unknown> };

const API = { FEATURE: marketplaceAPI.setFeature, LIMIT: marketplaceAPI.setLimit, SETTING: marketplaceAPI.setSetting } as const;

function initialValues(target: OverrideTarget): OverrideForm {
  const draft = target.kind === "SETTING" ? toDraft(target.meta, target.value) : { amount: "", unit: "H" as DurationUnit };
  return {
    enabled: target.kind === "FEATURE" ? !target.enabled : true,
    limit: target.kind === "LIMIT" && target.limit !== null ? String(target.limit) : "",
    amount: draft.amount,
    unit: draft.unit,
    reason: "",
    expiresAt: "",
  };
}

/** Give one marketplace a different feature, limit or rule than its plan, for good or until a time. */
export function OverrideDialog({ tenant, target, trigger }: { tenant: Tenant; target: OverrideTarget; trigger: React.ReactNode }) {
  const [open, setOpen] = useState(false);
  const mutation = useTenantMutation<Request>(tenant.id, API[target.kind], (req) => req);
  const form = useForm<OverrideForm>({ resolver: zodResolver(schema), values: initialValues(target) });

  const submit = form.handleSubmit((values) => {
    const common = { reason: values.reason, expiresAt: values.expiresAt ? new Date(values.expiresAt).toISOString() : null };
    let body: Record<string, unknown>;
    if (target.kind === "FEATURE") body = { ...common, enabled: values.enabled };
    else if (target.kind === "LIMIT") body = { ...common, limit: values.limit === "" ? null : Number(values.limit) };
    else {
      const parsed = fromDraft(target.meta, { amount: values.amount, unit: values.unit });
      if (!parsed.ok) return form.setError("amount", { message: parsed.message });
      body = { ...common, value: parsed.value };
    }
    mutation.mutate({ pathParams: { name: target.name }, body }, { onSuccess: () => setOpen(false) });
  });

  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>{trigger}</DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Override: {target.label}</DialogTitle>
            <DialogDescription>Only {tenant.name} is affected, and it applies within seconds. Without an end time it lasts until you remove it.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            {target.kind === "FEATURE" && (
              <Controller
                control={form.control}
                name="enabled"
                render={({ field }) => (
                  <Field orientation="horizontal">
                    <Switch id="override-enabled" checked={field.value} onCheckedChange={field.onChange} />
                    <FieldLabel htmlFor="override-enabled">{field.value ? "On for this marketplace" : "Off for this marketplace"}</FieldLabel>
                  </Field>
                )}
              />
            )}
            {target.kind === "LIMIT" && (
              <FormTextField control={form.control} name="limit" label="Limit" type="number" description="Leave empty for unlimited." />
            )}
            {target.kind === "SETTING" && (
              <Controller
                control={form.control}
                name="amount"
                render={({ field, fieldState }) => (
                  <Field data-invalid={fieldState.invalid}>
                    <FieldLabel htmlFor="override-value">Value</FieldLabel>
                    <SettingValueInput
                      id="override-value"
                      meta={target.meta}
                      draft={{ amount: field.value, unit: form.watch("unit") }}
                      onChange={(draft) => { field.onChange(draft.amount); form.setValue("unit", draft.unit); }}
                      invalid={fieldState.invalid}
                    />
                    {fieldState.error ? <FieldError errors={[fieldState.error]} /> : <FieldDescription>{target.meta.description}</FieldDescription>}
                  </Field>
                )}
              />
            )}
            <FormTextField control={form.control} name="expiresAt" label="Ends (optional)" type="datetime-local" description="After this the plan decides again." />
            <FormTextField control={form.control} name="reason" label="Reason" multiline />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save override"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
