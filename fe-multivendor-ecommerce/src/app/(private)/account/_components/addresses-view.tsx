"use client";

import { MapPin, Pencil, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { AddressDialog } from "@/components/addresses/address-dialog";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { EmptyState } from "@/components/shared/empty-state";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { type Address, formatAddress } from "@/lib/addresses/address";
import { useAddresses, useDeleteAddress } from "@/lib/addresses/address.query";

export function AddressesView() {
  const addresses = useAddresses();
  const remove = useDeleteAddress();
  const [editing, setEditing] = useState<Address | "new" | null>(null);
  return (
    <>
      <PageHeader title="Addresses" description="Where we deliver. The default is chosen first at checkout." actions={<Button onClick={() => setEditing("new")}><Plus /> Add address</Button>} />
      {addresses.isLoading && <PageSkeleton />}
      {addresses.data?.length === 0 && <EmptyState icon={MapPin} title="No addresses yet" description="Add one now or at checkout." />}
      <div className="grid gap-3 sm:grid-cols-2">
        {addresses.data?.map((a) => (
          <article key={a.id} className="flex flex-col gap-2 rounded-2xl border bg-card p-4 shadow-sm">
            <div className="flex items-start justify-between gap-2">
              <div>
                <p className="font-medium">{a.recipientName}</p>
                <p className="text-sm text-muted-foreground">{a.phone}</p>
              </div>
              <div className="flex gap-1">
                {a.label && <Badge variant="secondary">{a.label}</Badge>}
                {a.isDefault && <Badge>Default</Badge>}
              </div>
            </div>
            <p className="text-sm">{formatAddress(a)}</p>
            {a.landmark && <p className="text-sm text-muted-foreground">Near {a.landmark}</p>}
            <div className="mt-auto flex justify-end gap-1 pt-2">
              <Button variant="ghost" size="sm" onClick={() => setEditing(a)}><Pencil /> Edit</Button>
              <ConfirmDialog trigger={<Button variant="ghost" size="sm"><Trash2 /> Delete</Button>} title="Delete this address?"
                description="Orders already placed keep their address." confirmLabel="Delete" destructive onConfirm={() => remove.mutate(a.id)} />
            </div>
          </article>
        ))}
      </div>
      {editing && <AddressDialog address={editing === "new" ? undefined : editing} onClose={() => setEditing(null)} />}
    </>
  );
}
