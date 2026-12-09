"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { Controller, useForm } from "react-hook-form";
import { toast } from "sonner";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Field, FieldDescription, FieldError, FieldLabel } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { privateRoutePath } from "@/config/route-paths";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { FormSection } from "../../_components/form-section";
import { SettingValueInput } from "../../_components/setting-value-input";
import { FEATURE_LABEL, QUOTA_LABEL, SETTING_LABEL } from "../../_constants/platform.constants";
import type { Catalogue, Feature, Plan, Quota, Setting } from "../../_schema/platform.schema";
import { formatSettingValue, fromDraft, toDraft } from "../../_schema/setting-value";
import { type PlanForm as PlanFormValues, planFormSchema, type PlanRequest } from "../_schema/plan.schema";
import { useSavePlan } from "../_service/plan.query";

function defaults(catalogue: Catalogue, plan?: Plan): PlanFormValues {
  return {
    code: plan?.code ?? "",
    name: plan?.name ?? "",
    description: plan?.description ?? "",
    monthlyPrice: plan ? String(plan.monthlyPrice) : "",
    active: plan?.active ?? true,
    features: plan?.features ?? [],
    limits: Object.fromEntries(catalogue.quotas.map(({ quota }) => [quota, plan?.limits[quota]?.toString() ?? ""])) as Record<Quota, string>,
    settings: Object.fromEntries(
      catalogue.settings.map((meta) => {
        const value = plan?.settings[meta.setting];
        return [meta.setting, { custom: value !== undefined, ...toDraft(meta, value) }];
      }),
    ) as PlanFormValues["settings"],
  };
}

/** Turning a feature on turns on what it needs; turning one off turns off what needs it. */
function toggleFeature(catalogue: Catalogue, current: Feature[], feature: Feature, on: boolean): Feature[] {
  const set = new Set(current);
  if (on) {
    set.add(feature);
    const requires = catalogue.features.find((f) => f.feature === feature)?.requires;
    if (requires) set.add(requires);
  } else {
    set.delete(feature);
    catalogue.features.filter((f) => f.requires === feature).forEach((f) => set.delete(f.feature));
  }
  return catalogue.features.map((f) => f.feature).filter((f) => set.has(f));
}

export function PlanForm({ catalogue, plan }: { catalogue: Catalogue; plan?: Plan }) {
  const router = useRouter();
  const mutation = useSavePlan(plan?.id);
  const form = useForm<PlanFormValues>({ resolver: zodResolver(planFormSchema), defaultValues: defaults(catalogue, plan) });

  const onSubmit = form.handleSubmit((values) => {
    const ruleValues: Partial<Record<Setting, string>> = {};
    let invalid = false;
    for (const meta of catalogue.settings) {
      const row = values.settings[meta.setting];
      if (!row?.custom) continue;
      const parsed = fromDraft(meta, row);
      if (parsed.ok) ruleValues[meta.setting] = parsed.value;
      else {
        form.setError(`settings.${meta.setting}.amount`, { message: parsed.message });
        invalid = true;
      }
    }
    if (invalid) return;
    const body: PlanRequest = {
      code: values.code,
      name: values.name,
      description: values.description || null,
      monthlyPrice: Number(values.monthlyPrice),
      active: values.active,
      features: values.features,
      limits: Object.fromEntries(Object.entries(values.limits).filter(([, v]) => v !== "").map(([k, v]) => [k, Number(v)])),
      settings: ruleValues,
    };
    mutation.mutate(body, {
      onSuccess: ({ data }) => {
        toast.success(plan ? `${data.name} saved` : `${data.name} created`);
        router.push(privateRoutePath.platform.plans);
      },
      onError: (error) => applyFieldErrors(error, form.setError, ["code", "name", "description", "monthlyPrice"]),
    });
  });

  return (
    <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4 md:gap-6">
      <FormSection title="Plan" description={plan ? "The code cannot change. Changes apply at once to every marketplace on this plan." : "Marketplaces choose a plan when they are created."}>
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="name" label="Name" placeholder="Growth" />
          <FormTextField control={form.control} name="code" label="Code" placeholder="GROWTH" disabled={Boolean(plan)} />
          <FormTextField control={form.control} name="monthlyPrice" label="Monthly price (Rs)" type="number" />
          <Controller
            control={form.control}
            name="active"
            render={({ field }) => (
              <Field orientation="horizontal" className="sm:mt-6">
                <Switch id="plan-active" checked={field.value} onCheckedChange={field.onChange} />
                <FieldLabel htmlFor="plan-active">{field.value ? "Can be chosen for new marketplaces" : "Hidden from new marketplaces"}</FieldLabel>
              </Field>
            )}
          />
        </div>
        <FormTextField control={form.control} name="description" label="Description (optional)" multiline />
      </FormSection>

      <FormSection title="Features" description="What marketplaces on this plan can use.">
        <Controller
          control={form.control}
          name="features"
          render={({ field }) => (
            <div className="grid gap-3 sm:grid-cols-2">
              {catalogue.features.map(({ feature, requires, description }) => (
                <Field key={feature} orientation="horizontal" className="items-start rounded-xl border p-3">
                  <Checkbox
                    id={`feature-${feature}`}
                    checked={field.value.includes(feature)}
                    onCheckedChange={(on) => field.onChange(toggleFeature(catalogue, field.value, feature, on === true))}
                  />
                  <div className="grid gap-1">
                    <FieldLabel htmlFor={`feature-${feature}`}>{FEATURE_LABEL[feature]}</FieldLabel>
                    <FieldDescription>{description}{requires && ` Needs ${FEATURE_LABEL[requires]}.`}</FieldDescription>
                  </div>
                </Field>
              ))}
            </div>
          )}
        />
      </FormSection>

      <FormSection title="Limits" description="Leave a limit empty for unlimited.">
        <div className="grid gap-5 sm:grid-cols-3">
          {catalogue.quotas.map(({ quota, monthly, description }) => (
            <FormTextField key={quota} control={form.control} name={`limits.${quota}`} label={`${QUOTA_LABEL[quota]}${monthly ? " (monthly)" : ""}`} type="number" placeholder="Unlimited" description={description} />
          ))}
        </div>
      </FormSection>

      <FormSection title="Business rules" description="Leave a rule on its default unless this plan needs something different.">
        <div className="divide-y">
          {catalogue.settings.map((meta) => {
            return (
              <Controller
                key={meta.setting}
                control={form.control}
                name={`settings.${meta.setting}`}
                render={({ field, fieldState }) => {
                  const error = fieldState.error && "amount" in fieldState.error ? (fieldState.error as { amount?: { message?: string } }).amount : undefined;
                  return (
                    <div className="grid gap-3 py-4 first:pt-0 last:pb-0 md:grid-cols-[minmax(0,1fr)_minmax(0,1fr)] md:items-start">
                      <div className="space-y-1">
                        <p className="font-medium">{SETTING_LABEL[meta.setting]}</p>
                        <p className="text-sm text-muted-foreground">{meta.description}</p>
                      </div>
                      <div className="grid gap-2">
                        <Field orientation="horizontal">
                          <Switch
                            id={`custom-${meta.setting}`}
                            checked={field.value.custom}
                            onCheckedChange={(custom) => field.onChange({ ...field.value, custom })}
                          />
                          <FieldLabel htmlFor={`custom-${meta.setting}`}>
                            {field.value.custom ? "Custom value" : `Default: ${formatSettingValue(meta, meta.defaultValue)}`}
                          </FieldLabel>
                        </Field>
                        {field.value.custom && (
                          <Field data-invalid={Boolean(error)}>
                            <SettingValueInput meta={meta} draft={field.value} onChange={(draft) => field.onChange({ ...field.value, ...draft })} invalid={Boolean(error)} />
                            {error ? <FieldError errors={[error]} /> : meta.min !== null && (
                              <FieldDescription>Between {formatSettingValue(meta, meta.min)} and {formatSettingValue(meta, meta.max)}</FieldDescription>
                            )}
                          </Field>
                        )}
                      </div>
                    </div>
                  );
                }}
              />
            );
          })}
        </div>
      </FormSection>

      <div className="flex justify-end gap-2">
        <Button type="button" variant="ghost" asChild><Link href={privateRoutePath.platform.plans}>Cancel</Link></Button>
        <Button type="submit" size="lg" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : plan ? "Save plan" : "Create plan"}</Button>
      </div>
    </form>
  );
}
