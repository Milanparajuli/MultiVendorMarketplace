"use client";

import { Pencil, Plus, Trash2 } from "lucide-react";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { PageSkeleton } from "@/components/shared/page-skeleton";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { formatDate } from "@/lib/utils";
import { PERMISSION_LABEL } from "../../../_constants/seller.constants";
import { teamAPI } from "../_service/team.api";
import { type Member, useMembers, useTeamMutation } from "../_service/team.query";
import { MemberDialog } from "./member-dialog";

export function TeamView({ vendorId }: { vendorId: string }) {
  const members = useMembers(vendorId);
  const remove = useTeamMutation(vendorId, teamAPI.removeMember, (memberId: string) => ({ pathParams: { memberId } }));
  const [editing, setEditing] = useState<Member | "new" | null>(null);
  return (
    <>
      <PageHeader title="Team" description="People who help run the store, and what each may do." actions={<Button onClick={() => setEditing("new")}><Plus /> Add member</Button>} />
      {members.isLoading && <PageSkeleton />}
      <ul className="divide-y overflow-hidden rounded-2xl border bg-card shadow-sm">
        {members.data?.map((m) => (
          <li key={m.id} className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center">
            <div className="min-w-0 flex-1">
              <p className="truncate font-medium">{m.email}</p>
              <p className="text-xs text-muted-foreground">Since {formatDate(m.addedAt)}</p>
            </div>
            <div className="flex flex-wrap gap-1">
              {m.role === "OWNER"
                ? <Badge>Owner</Badge>
                : m.permissions.map((p) => <Badge key={p} variant="secondary">{PERMISSION_LABEL[p]?.label ?? p}</Badge>)}
            </div>
            {m.role === "STAFF" && (
              <div className="flex gap-1">
                <Button variant="ghost" size="icon-sm" aria-label={`Change ${m.email}`} onClick={() => setEditing(m)}><Pencil /></Button>
                <ConfirmDialog
                  trigger={<Button variant="ghost" size="icon-sm" aria-label={`Remove ${m.email}`}><Trash2 /></Button>}
                  title={`Remove ${m.email}?`} description="They lose access to this store at once." confirmLabel="Remove" destructive
                  onConfirm={() => remove.mutate(m.id)}
                />
              </div>
            )}
          </li>
        ))}
      </ul>
      {editing && <MemberDialog vendorId={vendorId} member={editing === "new" ? undefined : editing} onClose={() => setEditing(null)} />}
    </>
  );
}
