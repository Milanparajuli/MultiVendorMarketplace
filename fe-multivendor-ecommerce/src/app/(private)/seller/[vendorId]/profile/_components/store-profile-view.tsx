"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { z } from "zod";
import { PageHeader } from "@/components/layout/page-header";
import { ErrorState } from "@/components/shared/error-state";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Button } from "@/components/ui/button";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { plainText, singleLine } from "@/lib/forms/validators";
import type { Vendor } from "../../../_schema/seller.schema";
import { sellerAPI } from "../../../_service/seller.api";
import { useVendor, useVendorMutation } from "../../../_service/seller.query";

const optionalEmail = z.string().trim().max(254).refine((v) => !v || z.email().safeParse(v).success, "Enter a valid email address");
const optionalPhone = z.string().trim().regex(/^(\+?[1-9][0-9]{6,14})?$/, "Enter a valid phone number, e.g. +9779812345678");

const schema = z.object({
  displayName: singleLine(150),
  logoUrl: z.string().trim().max(500).regex(/^(https:\/\/\S{4,490})?$/, "An https:// link to the logo image"),
  description: plainText(4000),
  returnPolicy: plainText(4000),
  supportEmail: optionalEmail,
  supportPhone: optionalPhone,
});
type ProfileForm = z.infer<typeof schema>;
const FIELDS = ["displayName", "logoUrl", "description", "returnPolicy", "supportEmail", "supportPhone"];

function ProfileForm({ vendor }: { vendor: Vendor }) {
  const store = vendor.store;
  const save = useVendorMutation(vendor.id, sellerAPI.updateProfile, (v: ProfileForm) => ({
    displayName: v.displayName,
    logoUrl: v.logoUrl || null,
    description: v.description || null,
    returnPolicy: v.returnPolicy || null,
    supportEmail: v.supportEmail || null,
    supportPhone: v.supportPhone || null,
  }));
  const form = useForm<ProfileForm>({
    resolver: zodResolver(schema),
    defaultValues: {
      displayName: store?.displayName ?? vendor.businessName,
      logoUrl: store?.logoUrl ?? "",
      description: store?.description ?? "",
      returnPolicy: store?.returnPolicy ?? "",
      supportEmail: store?.supportEmail ?? "",
      supportPhone: store?.supportPhone ?? "",
    },
  });
  const submit = form.handleSubmit((v) =>
    save.mutate(v, { onSuccess: () => toast.success("Store profile saved"), onError: (e) => applyFieldErrors(e, form.setError, FIELDS) }),
  );
  return (
    <form onSubmit={submit} noValidate className="grid gap-6 rounded-2xl border bg-card p-5 shadow-sm md:p-6">
      <FieldGroup>
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="displayName" label="Store name" description="What shoppers see" />
          <FormTextField control={form.control} name="logoUrl" label="Logo link (optional)" placeholder="https://…" />
          <FormTextField control={form.control} name="supportEmail" label="Support email (optional)" type="email" />
          <FormTextField control={form.control} name="supportPhone" label="Support phone (optional)" type="tel" />
        </div>
        <FormTextField control={form.control} name="description" label="About the store" multiline />
        <FormTextField control={form.control} name="returnPolicy" label="Return policy" multiline description="Shown on your store page and products" />
      </FieldGroup>
      <div className="flex justify-end">
        <Button type="submit" disabled={save.isPending || !form.formState.isDirty}>{save.isPending ? "Saving…" : "Save"}</Button>
      </div>
    </form>
  );
}

export function StoreProfileView({ vendorId }: { vendorId: string }) {
  const vendor = useVendor(vendorId);
  return (
    <>
      <PageHeader title="Store profile" description="How your store appears to shoppers." />
      {vendor.isLoading ? <PageSkeleton /> : vendor.data ? <ProfileForm vendor={vendor.data} /> : <ErrorState onRetry={() => void vendor.refetch()} />}
    </>
  );
}
