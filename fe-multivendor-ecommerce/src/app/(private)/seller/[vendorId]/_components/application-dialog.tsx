"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type ApplicationForm, applicationSchema, toApplication, type Vendor } from "../../_schema/seller.schema";
import { sellerAPI } from "../../_service/seller.api";
import { useVendorMutation } from "../../_service/seller.query";
import { APPLICATION_FIELDS, ApplicationFields } from "../../_components/application-fields";

/** Correct the application the reviewers asked about, then send it back to them in one step. */
export function ApplicationDialog({ vendor }: { vendor: Vendor }) {
  const [open, setOpen] = useState(false);
  const save = useVendorMutation(vendor.id, sellerAPI.updateApplication, (v: ApplicationForm) => toApplication(v));
  const form = useForm<ApplicationForm>({
    resolver: zodResolver(applicationSchema),
    defaultValues: {
      businessName: vendor.businessName, ownerName: vendor.ownerName, contactEmail: vendor.contactEmail, contactPhone: vendor.contactPhone,
      businessAddress: vendor.businessAddress, pickupAddress: vendor.pickupAddress, registrationNumber: vendor.registrationNumber,
      taxNumber: vendor.taxNumber ?? "", categories: vendor.categories,
    },
  });
  const resubmit = useVendorMutation(vendor.id, sellerAPI.resubmit, () => undefined);
  const submit = form.handleSubmit((v) =>
    save.mutate(v, {
      onSuccess: () =>
        resubmit.mutate(undefined, {
          onSuccess: () => { setOpen(false); toast.success("Sent back for review"); },
        }),
      onError: (e) => applyFieldErrors(e, form.setError, APPLICATION_FIELDS),
    }),
  );
  const busy = save.isPending || resubmit.isPending;
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild><Button>Update application</Button></DialogTrigger>
      <DialogContent className="max-h-[90svh] overflow-y-auto sm:max-w-2xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Update your application</DialogTitle>
            <DialogDescription>Fix what the reviewers asked about. Saving sends it back to them.</DialogDescription>
          </DialogHeader>
          <FieldGroup><ApplicationFields control={form.control} /></FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={busy}>{busy ? "Sending…" : "Save and send for review"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
