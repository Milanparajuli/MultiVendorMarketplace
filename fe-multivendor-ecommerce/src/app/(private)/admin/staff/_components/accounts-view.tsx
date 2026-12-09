"use client";

import type { ColumnDef } from "@tanstack/react-table";
import { MoreHorizontal } from "lucide-react";
import { useMemo, useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { DataTable } from "@/components/shared/data-table";
import { ReasonDialog } from "@/components/shared/reason-dialog";
import { SearchInput } from "@/components/shared/search-input";
import { StatusBadge } from "@/components/shared/status-badge";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { useDebounce } from "@/hooks/use-debounce";
import type { Role } from "@/lib/auth/session-user";
import { formatDate, formatDateTime } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import { ACCOUNT_STATUS, ROLE_LABEL } from "../_constants/staff.constants";
import type { Account } from "../_schema/staff.schema";
import { useAccounts, useSetStatus } from "../_service/staff.query";
import { CreateAccountDialog } from "./create-account-dialog";
import { DevicesSheet } from "./devices-sheet";
import { RolesDialog } from "./roles-dialog";

const ROLE_FILTERS: Role[] = ["ADMIN", "MODERATOR", "FINANCE", "VENDOR_OWNER", "VENDOR_STAFF", "CUSTOMER"];

export function AccountsView() {
  const { user } = useAuth();
  const [search, setSearch] = useState("");
  const [role, setRole] = useState("ALL");
  const [page, setPage] = useState(0);
  const [editing, setEditing] = useState<Account | null>(null);
  const [disabling, setDisabling] = useState<Account | null>(null);
  const [viewing, setViewing] = useState<Account | null>(null);
  const q = useDebounce(search.trim());
  const accounts = useAccounts({ q: q || undefined, role: role === "ALL" ? undefined : (role as Role), page, size: 20 });
  const setStatus = useSetStatus();

  const columns = useMemo<ColumnDef<Account, unknown>[]>(() => [
    {
      header: "Account",
      cell: ({ row }) => (
        <div className="min-w-0">
          <p className="truncate font-medium">{row.original.fullName}</p>
          <p className="truncate text-xs text-muted-foreground">{row.original.email}{row.original.emailVerified ? "" : " · not verified"}</p>
        </div>
      ),
    },
    {
      header: "Roles",
      cell: ({ row }) => (
        <div className="flex flex-wrap gap-1">
          {row.original.roles.map((r) => <Badge key={r} variant="outline" className="rounded-full font-normal">{ROLE_LABEL[r]}</Badge>)}
        </div>
      ),
    },
    { header: "Status", cell: ({ row }) => <StatusBadge value={row.original.status} map={ACCOUNT_STATUS} /> },
    { header: "Last sign-in", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{row.original.lastLoginAt ? formatDateTime(row.original.lastLoginAt) : "Never"}</span> },
    { header: "Joined", cell: ({ row }) => <span className="whitespace-nowrap text-muted-foreground">{formatDate(row.original.createdAt)}</span> },
    {
      id: "actions",
      header: "",
      cell: ({ row }) => {
        const account = row.original;
        const self = account.id === user?.id;
        return (
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button variant="ghost" size="icon-sm" aria-label={`Actions for ${account.fullName}`}><MoreHorizontal /></Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent align="end">
              <DropdownMenuItem onSelect={() => setViewing(account)}>Devices</DropdownMenuItem>
              {!self && <DropdownMenuItem onSelect={() => setEditing(account)}>Change roles</DropdownMenuItem>}
              {!self && account.status === "ACTIVE" && <DropdownMenuItem variant="destructive" onSelect={() => setDisabling(account)}>Disable</DropdownMenuItem>}
              {!self && account.status === "DISABLED" && (
                <DropdownMenuItem onSelect={() => setStatus.mutate({ id: account.id, status: "ACTIVE", reason: "Re-enabled by an administrator" })}>Enable</DropdownMenuItem>
              )}
            </DropdownMenuContent>
          </DropdownMenu>
        );
      },
    },
  ], [user?.id, setStatus]);

  return (
    <>
      <PageHeader title="Accounts and staff" description="Everyone with an account here. Give staff the roles they need, and nothing more." actions={<CreateAccountDialog />} />
      <div className="flex flex-col gap-2 sm:flex-row">
        <SearchInput value={search} onChange={(v) => { setSearch(v); setPage(0); }} placeholder="Search name or email" />
        <Select value={role} onValueChange={(v) => { setRole(v); setPage(0); }}>
          <SelectTrigger className="h-9 w-full bg-card sm:w-44" aria-label="Role"><SelectValue /></SelectTrigger>
          <SelectContent>
            <SelectItem value="ALL">All roles</SelectItem>
            {ROLE_FILTERS.map((r) => <SelectItem key={r} value={r}>{ROLE_LABEL[r]}</SelectItem>)}
          </SelectContent>
        </Select>
      </div>
      <DataTable columns={columns} data={accounts.data?.content ?? []} isLoading={accounts.isLoading} page={accounts.data} onPageChange={setPage} emptyTitle="No accounts match" />
      {editing && <RolesDialog account={editing} onClose={() => setEditing(null)} />}
      <DevicesSheet account={viewing} onClose={() => setViewing(null)} />
      {disabling && (
        <DisableDialog account={disabling} onClose={() => setDisabling(null)} onSubmit={(reason) => setStatus.mutateAsync({ id: disabling.id, status: "DISABLED", reason })} isPending={setStatus.isPending} />
      )}
    </>
  );
}

/** Opened from the row menu: the shared reason dialog, already open. */
function DisableDialog({ account, onClose, onSubmit, isPending }: { account: Account; onClose: () => void; onSubmit: (reason: string) => Promise<unknown>; isPending: boolean }) {
  return (
    <ReasonDialog
      defaultOpen
      onOpenChange={(open) => !open && onClose()}
      title={`Disable ${account.fullName}?`}
      description="They are signed out everywhere and cannot sign in until enabled again."
      confirmLabel="Disable"
      destructive
      isPending={isPending}
      onSubmit={onSubmit}
    />
  );
}
