"use client";

import type { Control } from "react-hook-form";
import { FormCheckboxGroup } from "@/components/shared/form/form-checkbox-group";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Skeleton } from "@/components/ui/skeleton";
import { categoryCode } from "@/lib/catalog/categories";
import { usePublicCategories } from "@/lib/catalog/categories.query";
import type { ApplicationForm } from "../_schema/seller.schema";

export const APPLICATION_FIELDS = ["businessName", "ownerName", "contactEmail", "contactPhone", "businessAddress", "pickupAddress", "registrationNumber", "taxNumber", "categories"];

/** The application's fields, shared by applying and correcting an application. */
export function ApplicationFields({ control }: { control: Control<ApplicationForm> }) {
  const categories = usePublicCategories();
  const options = (categories.data ?? []).filter((c) => c.depth === 0).map((c) => ({ value: categoryCode(c.slug), label: c.name }));
  return (
    <>
      <div className="grid gap-5 sm:grid-cols-2">
        <FormTextField control={control} name="businessName" label="Business name" description="As registered" />
        <FormTextField control={control} name="ownerName" label="Owner's full name" autoComplete="name" />
        <FormTextField control={control} name="contactEmail" label="Contact email" type="email" autoComplete="email" />
        <FormTextField control={control} name="contactPhone" label="Contact phone" type="tel" autoComplete="tel" placeholder="+9779812345678" />
        <FormTextField control={control} name="registrationNumber" label="Registration number" />
        <FormTextField control={control} name="taxNumber" label="PAN / VAT number (optional)" />
      </div>
      <FormTextField control={control} name="businessAddress" label="Business address" multiline />
      <FormTextField control={control} name="pickupAddress" label="Pickup address" description="Where couriers collect parcels" multiline />
      {categories.isLoading
        ? <Skeleton className="h-24" />
        : <FormCheckboxGroup control={control} name="categories" legend="What will you sell?" options={options} />}
    </>
  );
}
