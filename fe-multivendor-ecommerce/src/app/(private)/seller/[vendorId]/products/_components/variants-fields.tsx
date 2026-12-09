"use client";

import { Plus, X } from "lucide-react";
import { type Control, useFieldArray, useFormState } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldError, FieldLegend, FieldSet } from "@/components/ui/field";
import type { NewProductForm } from "../_schema/product.schema";

/** The sellable versions of a new product: each has its own SKU and price; stock is added after. */
export function VariantsFields({ control }: { control: Control<NewProductForm> }) {
  const variants = useFieldArray({ control, name: "variants" });
  const { errors } = useFormState({ control, name: "variants" });
  const listError = errors.variants?.root?.message ?? errors.variants?.message;
  return (
    <FieldSet>
      <FieldLegend variant="label">Variants</FieldLegend>
      <p className="-mt-1 text-sm text-muted-foreground">Each colour, size or model you sell. Add stock for them on the Stock page.</p>
      {variants.fields.map((f, i) => (
        <div key={f.id} className="flex items-start gap-2">
          <div className="grid flex-1 gap-2 sm:grid-cols-[1fr_2fr_1fr]">
            <FormTextField control={control} name={`variants.${i}.sku`} label="SKU" placeholder="PHONE-BLK-128" />
            <FormTextField control={control} name={`variants.${i}.name`} label="Name" placeholder="Black / 128 GB" />
            <FormTextField control={control} name={`variants.${i}.price`} label="Price (Rs)" />
          </div>
          {variants.fields.length > 1 && <Button type="button" variant="ghost" size="icon" className="mt-6" aria-label={`Remove variant ${i + 1}`} onClick={() => variants.remove(i)}><X /></Button>}
        </div>
      ))}
      {listError && <FieldError>{listError}</FieldError>}
      {variants.fields.length < 50 && <Button type="button" variant="outline" size="sm" className="w-fit" onClick={() => variants.append({ sku: "", name: "", price: "" })}><Plus /> Add variant</Button>}
    </FieldSet>
  );
}
