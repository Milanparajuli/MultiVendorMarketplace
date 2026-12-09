"use client";

import { Plus, X } from "lucide-react";
import { type Control, useFieldArray } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { FieldLegend, FieldSet } from "@/components/ui/field";
import { usePublicCategories } from "@/lib/catalog/categories.query";
import type { ContentForm } from "../_schema/product.schema";

/**
 * What shoppers read: shared by the new-product page (whose form adds variants) and editing a product. Any form
 * containing ContentForm's fields works; the fields are addressed by ContentForm's names.
 */
export function ContentFields<T extends ContentForm>({ control: own }: { control: Control<T> }) {
  const control = own as unknown as Control<ContentForm>;
  const categories = usePublicCategories();
  const images = useFieldArray({ control, name: "images" });
  const specs = useFieldArray({ control, name: "specifications" });
  return (
    <>
      <div className="grid gap-5 sm:grid-cols-2">
        <FormTextField control={control} name="title" label="Title" />
        <FormSelectField control={control} name="categoryId" label="Category" placeholder={categories.isLoading ? "Loading…" : "Choose"}
          options={(categories.data ?? []).map((c) => ({ value: c.id, label: c.label }))} />
      </div>
      <FormTextField control={control} name="description" label="Description" multiline />
      <FieldSet>
        <FieldLegend variant="label">Photos</FieldLegend>
        <p className="-mt-1 text-sm text-muted-foreground">Up to 10 https links to the product&apos;s images; at least 3 to send it for review. The first is the main photo.</p>
        {images.fields.map((f, i) => (
          <div key={f.id} className="flex items-start gap-2">
            <div className="flex-1"><FormTextField control={control} name={`images.${i}.url`} label={`Photo ${i + 1}`} placeholder="https://…" /></div>
            <Button type="button" variant="ghost" size="icon" className="mt-6" aria-label={`Remove photo ${i + 1}`} onClick={() => images.remove(i)}><X /></Button>
          </div>
        ))}
        {images.fields.length < 10 && <Button type="button" variant="outline" size="sm" className="w-fit" onClick={() => images.append({ url: "" })}><Plus /> Add photo</Button>}
      </FieldSet>
      <FieldSet>
        <FieldLegend variant="label">Specifications</FieldLegend>
        {specs.fields.map((f, i) => (
          <div key={f.id} className="flex items-start gap-2">
            <div className="grid flex-1 gap-2 sm:grid-cols-[1fr_2fr]">
              <FormTextField control={control} name={`specifications.${i}.name`} label="Name" placeholder="Battery" />
              <FormTextField control={control} name={`specifications.${i}.value`} label="Value" placeholder="5000 mAh" />
            </div>
            <Button type="button" variant="ghost" size="icon" className="mt-6" aria-label={`Remove specification ${i + 1}`} onClick={() => specs.remove(i)}><X /></Button>
          </div>
        ))}
        {specs.fields.length < 30 && <Button type="button" variant="outline" size="sm" className="w-fit" onClick={() => specs.append({ name: "", value: "" })}><Plus /> Add specification</Button>}
      </FieldSet>
    </>
  );
}
