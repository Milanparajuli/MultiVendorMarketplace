"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Wand2 } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useForm, useWatch } from "react-hook-form";
import { toast } from "sonner";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { privateRoutePath } from "@/config/route-paths";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { generatePassword } from "@/lib/forms/generate-password";
import { marketplaceHost } from "@/lib/site/site";
import { formatCurrency } from "@/lib/utils";
import { usePlans } from "../../_service/platform.query";
import { type CreateTenantInput, createTenantSchema } from "../_schema/marketplace.schema";
import { useCreateTenant } from "../_service/marketplace.query";
import { FormSection } from "../../_components/form-section";

const FIELDS = [
  "slug", "planCode", "profile.name", "profile.legalName", "profile.contactEmail", "profile.contactPhone",
  "admin.fullName", "admin.email", "admin.phone", "admin.password",
] as const;

const EMPTY: CreateTenantInput = {
  slug: "",
  planCode: "",
  profile: { name: "", legalName: "", contactEmail: "", contactPhone: "" },
  admin: { fullName: "", email: "", phone: "", password: "" },
};

export function CreateMarketplaceForm() {
  const router = useRouter();
  const plans = usePlans();
  const mutation = useCreateTenant();
  const form = useForm<CreateTenantInput>({ resolver: zodResolver(createTenantSchema), defaultValues: EMPTY });
  const slug = useWatch({ control: form.control, name: "slug" });

  const planOptions = (plans.data ?? [])
    .filter((plan) => plan.active)
    .map((plan) => ({ value: plan.code, label: `${plan.name} · ${formatCurrency(plan.monthlyPrice)} a month` }));

  const onSubmit = form.handleSubmit((values) =>
    mutation.mutate(values, {
      onSuccess: ({ data }) => {
        toast.success(`${data.name} is being set up`);
        router.push(privateRoutePath.platform.marketplace(data.id));
      },
      onError: (error) => applyFieldErrors(error, form.setError, FIELDS),
    }),
  );

  const fillPassword = () => {
    form.setValue("admin.password", generatePassword(), { shouldValidate: true, shouldDirty: true });
    toast.info("Password generated", { description: "It is shown in the field: copy it now and give it to the administrator securely." });
  };

  return (
    <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4 md:gap-6">
      <FormSection title="Address and plan" description="The address cannot change later. The plan decides features and limits; you can change it any time.">
        <FormTextField
          control={form.control}
          name="slug"
          label="Address"
          placeholder="himalbazaar"
          description={`The marketplace opens at ${marketplaceHost(slug.trim().toLowerCase() || "your-name")}`}
        />
        <FormSelectField
          control={form.control}
          name="planCode"
          label="Plan"
          options={planOptions}
          placeholder={plans.isLoading ? "Loading plans…" : planOptions.length ? "Choose a plan" : "Create an active plan first"}
          disabled={plans.isLoading || planOptions.length === 0}
        />
      </FormSection>

      <FormSection title="Business" description="Shown to customers and used on invoices.">
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="profile.name" label="Marketplace name" placeholder="Himal Bazaar" />
          <FormTextField control={form.control} name="profile.legalName" label="Registered business name" />
          <FormTextField control={form.control} name="profile.contactEmail" label="Contact email" type="email" />
          <FormTextField control={form.control} name="profile.contactPhone" label="Contact phone" type="tel" placeholder="+9779812345678" />
        </div>
      </FormSection>

      <FormSection title="First administrator" description="Signs in at the marketplace's address to run it. Give them the password over a secure channel; they can change it after signing in.">
        <div className="grid gap-5 sm:grid-cols-2">
          <FormTextField control={form.control} name="admin.fullName" label="Full name" autoComplete="off" />
          <FormTextField control={form.control} name="admin.email" label="Email" type="email" autoComplete="off" />
          <FormTextField control={form.control} name="admin.phone" label="Phone" type="tel" placeholder="+9779812345678" autoComplete="off" />
          <div className="grid gap-2">
            <FormTextField control={form.control} name="admin.password" label="Password" type="text" autoComplete="new-password" description="At least 10 characters, with a letter and a number." />
            <Button type="button" variant="outline" size="sm" className="justify-self-start" onClick={fillPassword}>
              <Wand2 /> Generate a strong password
            </Button>
          </div>
        </div>
      </FormSection>

      <div className="flex justify-end gap-2">
        <Button type="button" variant="ghost" asChild>
          <Link href={privateRoutePath.platform.marketplaces}>Cancel</Link>
        </Button>
        <Button type="submit" size="lg" disabled={mutation.isPending}>
          {mutation.isPending ? "Creating…" : "Create marketplace"}
        </Button>
      </div>
    </form>
  );
}
