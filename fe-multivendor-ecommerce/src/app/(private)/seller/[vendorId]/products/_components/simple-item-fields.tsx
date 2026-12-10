"use client";

import type { Control } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { FieldLegend, FieldSet } from "@/components/ui/field";
import type { NewProductForm } from "../_schema/product.schema";

/** A product sold as one item: its own SKU and price; stock is added on the Stock page like a variant's. */
export function SimpleItemFields({ control }: { control: Control<NewProductForm> }) {
  return (
    <FieldSet>
      <FieldLegend variant="label">Item</FieldLegend>
      <p className="-mt-1 text-sm text-muted-foreground">One item, no colours or sizes. Add stock for it on the Stock page.</p>
      <div className="grid gap-2 sm:grid-cols-2">
        <FormTextField control={control} name="simple.sku" label="SKU" placeholder="BOOK-MUNA-MADAN" />
        <FormTextField control={control} name="simple.price" label="Price (Rs)" />
      </div>
    </FieldSet>
  );
}
