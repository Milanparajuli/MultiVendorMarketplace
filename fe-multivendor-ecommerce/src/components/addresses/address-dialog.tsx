"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Controller, useForm } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Field, FieldGroup, FieldLabel } from "@/components/ui/field";
import { type Address, ADDRESS_FIELDS, type AddressForm, addressDefaults, addressSchema, PROVINCES, toAddressBody } from "@/lib/addresses/address";
import { useSaveAddress } from "@/lib/addresses/address.query";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { useAuth } from "@/providers/auth-context";

/** Add or change a delivery address. `onSaved` receives the saved address (checkout selects it). */
export function AddressDialog({ address, onClose, onSaved }: { address?: Address; onClose: () => void; onSaved?: (a: Address) => void }) {
  const { user } = useAuth();
  const save = useSaveAddress(address?.id);
  const form = useForm<AddressForm>({ resolver: zodResolver(addressSchema), defaultValues: addressDefaults(address, user?.fullName ?? "") });
  const submit = form.handleSubmit((v) =>
    save.mutate(toAddressBody(v), {
      onSuccess: (res) => { onSaved?.(res.data); onClose(); },
      onError: (e) => applyFieldErrors(e, form.setError, ADDRESS_FIELDS),
    }),
  );
  return (
    <Dialog open onOpenChange={(o) => !o && onClose()}>
      <DialogContent className="max-h-[90svh] overflow-y-auto sm:max-w-xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{address ? "Change address" : "New delivery address"}</DialogTitle>
            <DialogDescription>Couriers use this to find you; add a landmark if the street is hard to find.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="recipientName" label="Receiver's name" autoComplete="name" />
              <FormTextField control={form.control} name="phone" label="Phone" type="tel" autoComplete="tel" />
              <FormSelectField control={form.control} name="province" label="Province" options={PROVINCES.map((p) => ({ value: p, label: p }))} />
              <FormTextField control={form.control} name="district" label="District" />
              <FormTextField control={form.control} name="city" label="City / municipality" />
              <FormTextField control={form.control} name="area" label="Area, street, house" />
              <FormTextField control={form.control} name="landmark" label="Landmark (optional)" />
              <FormTextField control={form.control} name="label" label="Label (optional)" placeholder="Home, Office" />
            </div>
            <Controller control={form.control} name="makeDefault" render={({ field }) => (
              <Field orientation="horizontal">
                <Checkbox id="address-default" checked={field.value} onCheckedChange={(v) => field.onChange(v === true)} />
                <FieldLabel htmlFor="address-default" className="font-normal">Use by default at checkout</FieldLabel>
              </Field>
            )} />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={save.isPending}>{save.isPending ? "Saving…" : "Save address"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
