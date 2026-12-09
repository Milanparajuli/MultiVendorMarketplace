"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { Controller, useForm, useWatch } from "react-hook-form";
import { FormSelectField } from "@/components/shared/form/form-select-field";
import { FormTextField } from "@/components/shared/form/form-text-field";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Field, FieldGroup, FieldLabel } from "@/components/ui/field";
import { Switch } from "@/components/ui/switch";
import { applyFieldErrors } from "@/lib/forms/apply-field-errors";
import { fromLocalInput, toLocalInput } from "@/lib/forms/datetime-local";
import { bpsToPercent, percentToBps } from "@/lib/forms/percent";
import { type Coupon, type CouponForm, couponFormSchema } from "../_schema/coupon.schema";
import { useSaveCoupon } from "../_service/coupon.query";

const TYPES = [{ value: "PERCENT", label: "Percentage off" }, { value: "FIXED", label: "Fixed amount off" }];
const num = (v: string) => (v === "" ? null : Number(v));
const str = (v: number | null | undefined) => (v === null || v === undefined ? "" : String(v));

export function CouponDialog({ coupon, onClose }: { coupon?: Coupon; onClose: () => void }) {
  const mutation = useSaveCoupon(coupon?.id);
  const form = useForm<CouponForm>({
    resolver: zodResolver(couponFormSchema),
    defaultValues: {
      code: coupon?.code ?? "",
      description: coupon?.description ?? "",
      discountType: coupon?.discountType ?? "PERCENT",
      amount: coupon ? (coupon.discountType === "PERCENT" ? bpsToPercent(coupon.discountValue) : String(coupon.discountValue)) : "",
      maxDiscount: str(coupon?.maxDiscount),
      minOrderValue: str(coupon?.minOrderValue),
      startsAt: toLocalInput(coupon?.startsAt ?? new Date().toISOString()),
      endsAt: toLocalInput(coupon?.endsAt),
      usageLimit: str(coupon?.usageLimit),
      perCustomerLimit: str(coupon?.perCustomerLimit ?? 1),
      active: coupon?.active ?? true,
    },
  });
  const type = useWatch({ control: form.control, name: "discountType" });
  const submit = form.handleSubmit((v) =>
    mutation.mutate(
      {
        code: v.code.toUpperCase(),
        description: v.description || null,
        discountType: v.discountType,
        discountValue: v.discountType === "PERCENT" ? percentToBps(v.amount) : Number(v.amount),
        maxDiscount: v.discountType === "PERCENT" ? num(v.maxDiscount) : null,
        minOrderValue: num(v.minOrderValue),
        startsAt: fromLocalInput(v.startsAt),
        endsAt: fromLocalInput(v.endsAt),
        usageLimit: num(v.usageLimit),
        perCustomerLimit: num(v.perCustomerLimit),
        active: v.active,
      },
      { onSuccess: onClose, onError: (e) => applyFieldErrors(e, form.setError, ["code", "description", "startsAt", "endsAt"]) },
    ),
  );
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="sm:max-w-xl">
        <form onSubmit={submit} noValidate className="grid gap-6">
          <DialogHeader>
            <DialogTitle>{coupon ? `Edit ${coupon.code}` : "New coupon"}</DialogTitle>
            <DialogDescription>Customers type the code at checkout. The marketplace pays for the discount.</DialogDescription>
          </DialogHeader>
          <FieldGroup>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormTextField control={form.control} name="code" label="Code" placeholder="DASHAIN10" />
              <FormSelectField control={form.control} name="discountType" label="Discount" options={TYPES} />
              <FormTextField control={form.control} name="amount" label={type === "PERCENT" ? "Percent off" : "Rupees off"} />
              {type === "PERCENT"
                ? <FormTextField control={form.control} name="maxDiscount" label="At most (Rs, optional)" type="number" />
                : <span className="hidden sm:block" />}
              <FormTextField control={form.control} name="startsAt" label="Starts" type="datetime-local" />
              <FormTextField control={form.control} name="endsAt" label="Ends" type="datetime-local" />
              <FormTextField control={form.control} name="minOrderValue" label="Minimum order (Rs, optional)" type="number" />
              <FormTextField control={form.control} name="usageLimit" label="Total uses (optional)" type="number" placeholder="No limit" />
              <FormTextField control={form.control} name="perCustomerLimit" label="Uses per customer" type="number" />
            </div>
            <FormTextField control={form.control} name="description" label="Description (optional)" />
            <Controller
              control={form.control}
              name="active"
              render={({ field }) => (
                <Field orientation="horizontal">
                  <Switch id="coupon-active" checked={field.value} onCheckedChange={field.onChange} />
                  <FieldLabel htmlFor="coupon-active">{field.value ? "On" : "Off: cannot be used"}</FieldLabel>
                </Field>
              )}
            />
          </FieldGroup>
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose}>Cancel</Button>
            <Button type="submit" disabled={mutation.isPending}>{mutation.isPending ? "Saving…" : "Save coupon"}</Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}
