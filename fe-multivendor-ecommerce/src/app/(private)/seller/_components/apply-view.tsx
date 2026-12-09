"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { PageHeader } from "@/components/layout/page-header";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Field, FieldError, FieldGroup, FieldLabel } from "@/components/ui/field";
import { privateRoutePath } from "@/config/route-paths";
import { VENDOR_AGREEMENT_VERSION } from "@/config/seller";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { useAuth } from "@/providers/auth-context";
import { type ApplicationForm, applicationSchema, toApplication } from "../_schema/seller.schema";
import { useApply } from "../_service/seller.query";
import { APPLICATION_FIELDS, ApplicationFields } from "./application-fields";

export function ApplyView({ marketplace }: { marketplace: string }) {
  const router = useRouter();
  const { user } = useAuth();
  const apply = useApply();
  const [accepted, setAccepted] = useState(false);
  const [mustAccept, setMustAccept] = useState(false);
  const form = useForm<ApplicationForm>({
    resolver: zodResolver(applicationSchema),
    defaultValues: {
      businessName: "", ownerName: user?.fullName ?? "", contactEmail: user?.email ?? "", contactPhone: "", businessAddress: "",
      pickupAddress: "", registrationNumber: "", taxNumber: "", categories: [],
    },
  });
  const submit = form.handleSubmit((application) => {
    if (!accepted) return setMustAccept(true);
    apply.mutate(
      { application: toApplication(application), agreementVersion: VENDOR_AGREEMENT_VERSION, acceptAgreement: true },
      {
        onSuccess: (res) => {
          router.replace(privateRoutePath.seller.overview(res.data.id));
          router.refresh();
        },
        onError: (e) => applyFieldErrors(e, form.setError, APPLICATION_FIELDS, "application."),
      },
    );
  });
  return (
    <>
      <PageHeader title="Open a store" description={`Tell ${marketplace} about your business. The team reviews it and lets you know.`} />
      <form onSubmit={submit} noValidate className="grid gap-6 rounded-2xl border bg-card p-5 shadow-sm md:p-6">
        <FieldGroup>
          <ApplicationFields control={form.control} />
          <Field orientation="horizontal" data-invalid={mustAccept && !accepted}>
            <Checkbox id="accept" checked={accepted} onCheckedChange={(v) => setAccepted(v === true)} aria-invalid={mustAccept && !accepted} />
            <div className="grid gap-1">
              <FieldLabel htmlFor="accept" className="font-normal">I accept the seller agreement (version {VENDOR_AGREEMENT_VERSION}).</FieldLabel>
              {mustAccept && !accepted && <FieldError>Accept the seller agreement to apply</FieldError>}
            </div>
          </Field>
        </FieldGroup>
        <div className="flex justify-end">
          <Button type="submit" disabled={apply.isPending}>{apply.isPending ? "Sending…" : "Send application"}</Button>
        </div>
      </form>
    </>
  );
}
