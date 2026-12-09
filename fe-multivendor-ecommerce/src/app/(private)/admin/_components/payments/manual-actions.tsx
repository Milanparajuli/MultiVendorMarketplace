"use client";

import { X } from "lucide-react";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { Button } from "@/components/ui/button";
import type { ManualPayment } from "../../_schema/payment.schema";
import { paymentAPI } from "../../_service/payment.api";
import { usePaymentMutation } from "../../_service/payment.query";
import { VerifyManualDialog } from "./verify-manual-dialog";

/** Verify or reject a reported transfer, QR payment or cash. */
export function ManualActions({ payment }: { payment: ManualPayment }) {
  const reject = usePaymentMutation(paymentAPI.rejectManual, (reason: string) => ({ pathParams: { id: payment.id }, body: { reason } }));
  if (payment.status !== "SUBMITTED") return null;
  return (
    <div className="flex justify-end gap-1">
      <ReasonDialog
        trigger={<Button variant="ghost" size="sm"><X /> Reject</Button>}
        title="It did not arrive?"
        description="Nothing is credited. The customer sees your reason and can report it again."
        confirmLabel="Reject"
        destructive
        maxLength={300}
        placeholder="e.g. No transfer with this reference reached our account."
        isPending={reject.isPending}
        onSubmit={(reason) => reject.mutateAsync(reason)}
      />
      <VerifyManualDialog payment={payment} />
    </div>
  );
}
