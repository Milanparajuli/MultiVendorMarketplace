"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Pencil } from "lucide-react";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { FieldGroup } from "@/components/ui/field";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { type ProfileInput, profileSchema, type Tenant } from "../_schema/marketplace.schema";
import { marketplaceAPI } from "../_service/marketplace.api";
import { useTenantMutation } from "../_service/marketplace.query";

export function ProfileDialog({ tenant }: { tenant: Tenant }) {
  const [open, setOpen] = useState(false);
  const mutation = useTenantMutation<ProfileInput>(tenant.id, marketplaceAPI.updateProfile, (body) => ({ body }));
  const form = useForm<ProfileInput>({
    resolver: zodResolver(profileSchema),
    values: { name: tenant.name, legalName: tenant.legalName, contactEmail: tenant.contactEmail, contactPhone: tenant.contactPhone },
  });
  const submit = form.handleSubmit((body) =>
    mutation.mutate(body, {
      onSuccess: () => setOpen(false),
      onError: (error) => applyFieldErrors(error, form.setError, ["name", "legalName", "contactEmail", "contactPhone"]),
    }),
  );
  return (
    <Dialog open={open} onOpenChange={setOpen}>
      <DialogTrigger asChild>
        <Button variant="ghost" size="icon-sm" aria-label="Edit business details"><Pencil /></Button>
      </DialogTrigger>
      <DialogContent>
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>Business details</DialogTitle>
            <DialogDescription>The address ({tenant.slug}) cannot change.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <FormTextField control={form.control} name="name" label="Marketplace name" />
            <FormTextField control={form.control} name="legalName" label="Registered business name" />
            <FormTextField control={form.control} name="contactEmail" label="Contact email" type="email" />
            <FormTextField control={form.control} name="contactPhone" label="Contact phone" type="tel" />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={() => setOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
