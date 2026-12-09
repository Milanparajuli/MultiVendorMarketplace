"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Plus } from "lucide-react";
import { useState } from "react";
import { Controller, useForm, useWatch } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { Field, FieldError, FieldGroup, FieldLabel } from "@/components/ui/field";
import { bpsToPercent, outsideRange, percentToBps } from "@/lib/forms/percent";
import { StorePicker } from "../../_components/store-picker";
import type { CommissionRange, LabelledCategory, StoreSummary } from "../../_schema/admin-shared.schema";
import { SCOPE_OPTIONS } from "../_constants/commission.constants";
import { type RuleForm, ruleFormSchema } from "../_schema/commission.schema";
import { useCreateRule } from "../_service/commission.query";

const iso = (local?: string) => (local ? new Date(local).toISOString() : null);

export function RuleDialog({ categories, range }: { categories: LabelledCategory[]; range: CommissionRange | undefined }) {
  const [open, setOpen] = useState(false);
  const [store, setStore] = useState<StoreSummary | null>(null);
  const mutation = useCreateRule();
  const form = useForm<RuleForm>({
    resolver: zodResolver(ruleFormSchema),
    defaultValues: { scope: "STORE", vendorId: "", categoryId: "", ratePercent: "", startsAt: "", endsAt: "", note: "" },
  });
  const scope = useWatch({ control: form.control, name: "scope" });
  const needsStore = scope === "STORE" || scope === "STORE_CATEGORY";
  const needsCategory = scope === "CATEGORY" || scope === "STORE_CATEGORY";

  const close = () => { setOpen(false); form.reset(); setStore(null); };
  const submit = form.handleSubmit((v) => {
    const message = outsideRange(v.ratePercent, range);
    if (message) return form.setError("ratePercent", { message });
    mutation.mutate(
      {
        vendorId: needsStore ? (v.vendorId ?? null) : null,
        categoryId: needsCategory ? (v.categoryId ?? null) : null,
        rateBps: percentToBps(v.ratePercent),
        startsAt: iso(v.startsAt),
        endsAt: iso(v.endsAt),
        note: v.note || null,
      },
      { onSuccess: close },
    );
  });

  return (
    <Dialog open={open} onOpenChange={(o) => (o ? setOpen(true) : close())}>
      <DialogTrigger asChild><Button><Plus /> New rule</Button></DialogTrigger>
      <DialogContent className="sm:max-w-xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>New commission rule</DialogTitle>
            <DialogDescription>
              Rules covering the same thing cannot overlap in time.
              {range && ` Allowed: ${bpsToPercent(range.minBps)}% to ${bpsToPercent(range.maxBps)}%.`}
            </DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormSelectField
              control={form.control}
              name="scope"
              label="Applies to"
              options={SCOPE_OPTIONS.map((o) => ({ value: o.value, label: o.label }))}
              description={SCOPE_OPTIONS.find((o) => o.value === scope)?.help}
            />
            {needsStore && (
              <Controller
                control={form.control}
                name="vendorId"
                render={({ fieldState }) => (
                  <Field data-invalid={fieldState.invalid}>
                    <FieldLabel>Store{store ? `: ${store.businessName}` : ""}</FieldLabel>
                    <StorePicker value={store} onChange={(s) => { setStore(s); form.setValue("vendorId", s?.id ?? "", { shouldValidate: true }); }} />
                    {fieldState.error && <FieldError errors={[fieldState.error]} />}
                  </Field>
                )}
              />
            )}
            {needsCategory && (
              <FormSelectField control={form.control} name="categoryId" label="Category" options={categories.map((c) => ({ value: c.id, label: c.label }))} />
            )}
            <div className="grid gap-5 sm:grid-cols-3">
              <FormTextField control={form.control} name="ratePercent" label="Commission (%)" />
              <FormTextField control={form.control} name="startsAt" label="Starts (empty: now)" type="datetime-local" />
              <FormTextField control={form.control} name="endsAt" label="Ends (optional)" type="datetime-local" />
            </div>
            <FormTextField control={form.control} name="note" label="Note (optional)" multiline placeholder="e.g. Launch offer agreed with the store" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={close}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Add rule"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
