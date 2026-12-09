"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Controller, useForm } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Field, FieldGroup, FieldLabel } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { bpsToPercent, outsideRange, percentToBps } from "@/lib/forms/percent";
import type { CommissionRange, LabelledCategory } from "../../_schema/admin-shared.schema";
import { type CategoryForm, categoryFormSchema, MAX_DEPTH } from "../_schema/category.schema";
import { useSaveCategory } from "../_service/category.query";

const ROOT = "ROOT";

interface CategoryDialogProps {
  /** Absent: a new category. */
  category?: LabelledCategory;
  /** For a new category: where it goes (absent or ROOT for the top level). */
  parentId?: string;
  categories: LabelledCategory[];
  range: CommissionRange | undefined;
  onClose: () => void;
}

export function CategoryDialog({ category, parentId, categories, range, onClose }: CategoryDialogProps) {
  const mutation = useSaveCategory(category?.id);
  const parent = categories.find((c) => c.id === (category?.parentId ?? parentId));
  const form = useForm<CategoryForm>({
    resolver: zodResolver(categoryFormSchema),
    defaultValues: {
      parentId: category?.parentId ?? parentId ?? ROOT,
      name: category?.name ?? "",
      commissionPercent: bpsToPercent(category?.commissionRateBps ?? parent?.commissionRateBps ?? range?.minBps ?? 1000),
      returnWindowDays: String(category?.returnWindowDays ?? parent?.returnWindowDays ?? 7),
      active: category?.active ?? true,
    },
  });
  const parentOptions = [
    { value: ROOT, label: "Top level" },
    ...categories.filter((c) => c.depth < MAX_DEPTH && c.active).map((c) => ({ value: c.id, label: c.label })),
  ];

  const submit = form.handleSubmit((values) => {
    const bps = percentToBps(values.commissionPercent);
    // An unchanged rate may stay even if the platform narrowed the range since.
    const message = category && bps === category.commissionRateBps ? null : outsideRange(values.commissionPercent, range);
    if (message) return form.setError("commissionPercent", { message });
    mutation.mutate(
      {
        ...(category ? { active: values.active } : { parentId: values.parentId === ROOT ? null : values.parentId }),
        name: values.name,
        commissionRateBps: bps,
        returnWindowDays: Number(values.returnWindowDays),
      },
      {
        onSuccess: onClose,
        onError: (error) => applyFieldErrors(error, form.setError, ["name"]),
      },
    );
  });

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{category ? `Edit ${category.name}` : "New category"}</DialogTitle>
            <DialogDescription>
              The commission applies to sales in this category unless a commission rule says otherwise.
              {range && ` Allowed: ${bpsToPercent(range.minBps)}% to ${bpsToPercent(range.maxBps)}%.`}
            </DialogDescription>
          </DialogHeader>
          <FieldGroup>
            {!category && <FormSelectField control={form.control} name="parentId" label="Inside" options={parentOptions} />}
            <FormTextField control={form.control} name="name" label="Name" />
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="commissionPercent" label="Commission (%)" />
              <FormTextField control={form.control} name="returnWindowDays" label="Return window (days)" type="number" />
            </div>
            {category && (
              <Controller
                control={form.control}
                name="active"
                render={({ field }) => (
                  <Field orientation="horizontal">
                    <Switch id="category-active" checked={field.value} onCheckedChange={field.onChange} />
                    <FieldLabel htmlFor="category-active">{field.value ? "Stores can list products here" : "Hidden: no new listings"}</FieldLabel>
                  </Field>
                )}
              />
            )}
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
