"use client";

import { type Control, type FieldPath, type FieldValues, useController } from "react-hook-form";
import { Field, FieldDescription, FieldError, FieldLabel } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";

interface FormTextFieldProps<T extends FieldValues> {
  control: Control<T>;
  name: FieldPath<T>;
  label: string;
  description?: string;
  placeholder?: string;
  type?: "text" | "email" | "password" | "tel" | "number" | "url" | "datetime-local";
  autoComplete?: string;
  multiline?: boolean;
  disabled?: boolean;
}

export function FormTextField<T extends FieldValues>({ control, name, label, description, placeholder, type = "text", autoComplete, multiline, disabled }: FormTextFieldProps<T>) {
  const { field, fieldState } = useController({ control, name });
  const id = `field-${name}`;
  const common = {
    id,
    name: field.name,
    value: (field.value ?? "") as string | number,
    onChange: field.onChange,
    onBlur: field.onBlur,
    ref: field.ref,
    placeholder,
    disabled,
    "aria-invalid": fieldState.invalid,
  };
  return (
    <Field data-invalid={fieldState.invalid}>
      <FieldLabel htmlFor={id}>{label}</FieldLabel>
      {multiline ? <Textarea {...common} rows={3} /> : <Input {...common} type={type} autoComplete={autoComplete} />}
      {description && !fieldState.error && <FieldDescription>{description}</FieldDescription>}
      {fieldState.error && <FieldError errors={[fieldState.error]} />}
    </Field>
  );
}
