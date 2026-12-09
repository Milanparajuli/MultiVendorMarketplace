"use client";

import { type Control, type FieldPath, type FieldValues, useController } from "react-hook-form";
import { Checkbox } from "@/components/ui/checkbox";
import { Field, FieldDescription, FieldError, FieldLabel, FieldLegend, FieldSet } from "@/components/ui/field";

interface Option {
  value: string;
  label: string;
  description?: string;
}

interface FormCheckboxGroupProps<T extends FieldValues> {
  control: Control<T>;
  name: FieldPath<T>;
  legend: string;
  options: Option[];
}

/** A string[] field as a list of checkboxes, kept in the options' order. */
export function FormCheckboxGroup<T extends FieldValues>({ control, name, legend, options }: FormCheckboxGroupProps<T>) {
  const { field, fieldState } = useController({ control, name });
  const value = (field.value ?? []) as string[];
  const toggle = (option: string, on: boolean) =>
    field.onChange(options.map((o) => o.value).filter((v) => (v === option ? on : value.includes(v))));
  return (
    <FieldSet data-invalid={fieldState.invalid}>
      <FieldLegend variant="label">{legend}</FieldLegend>
      <div className="grid gap-2 sm:grid-cols-2">
        {options.map((option) => (
          <Field key={option.value} orientation="horizontal" className="items-start rounded-xl border p-3">
            <Checkbox id={`${name}-${option.value}`} checked={value.includes(option.value)} onCheckedChange={(on) => toggle(option.value, on === true)} />
            <div className="grid gap-0.5">
              <FieldLabel htmlFor={`${name}-${option.value}`}>{option.label}</FieldLabel>
              {option.description && <FieldDescription>{option.description}</FieldDescription>}
            </div>
          </Field>
        ))}
      </div>
      {fieldState.error && <FieldError errors={[fieldState.error]} />}
    </FieldSet>
  );
}
