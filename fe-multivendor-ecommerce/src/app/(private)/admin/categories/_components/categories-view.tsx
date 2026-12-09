"use client";

import { FolderTree, Pencil, Plus } from "lucide-react";
import { useState } from "react";
import { PageHeader } from "@/components/layout/page-header";
import { EmptyState } from "@/components/shared/empty-state";
import { ErrorState } from "@/components/shared/error-state";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";
import { hasAnyRole } from "@/lib/auth/session-user";
import { formatBps } from "@/lib/utils";
import { useAuth } from "@/providers/auth-context";
import type { LabelledCategory } from "../../_schema/admin-shared.schema";
import { useCategories, useCommissionRange } from "../../_service/admin-shared.query";
import { MAX_DEPTH } from "../_schema/category.schema";
import { CategoryDialog } from "./category-dialog";

type Editing = { category?: LabelledCategory; parentId?: string } | null;

export function CategoriesView() {
  const { user } = useAuth();
  const canEdit = hasAnyRole(user, "ADMIN");
  const categories = useCategories();
  const range = useCommissionRange(canEdit);
  const [editing, setEditing] = useState<Editing>(null);

  return (
    <>
      <PageHeader
        title="Categories"
        description="Where products are listed, up to three levels deep, with each category's commission and return window."
        actions={canEdit && <Button onClick={() => setEditing({})}><Plus /> New category</Button>}
      />
      <div className="rounded-2xl border bg-card shadow-sm">
        {categories.isLoading && <div className="space-y-2 p-5">{[0, 1, 2, 3].map((i) => <Skeleton key={i} className="h-10" />)}</div>}
        {categories.isError && <ErrorState onRetry={() => void categories.refetch()} />}
        {categories.data?.length === 0 && (
          <EmptyState icon={FolderTree} title="No categories yet" description="Stores need at least one category to list products." action={canEdit && <Button onClick={() => setEditing({})}>Create the first</Button>} />
        )}
        <ul className="divide-y">
          {categories.data?.map((c) => (
            <li key={c.id} className="flex items-center gap-3 px-5 py-3">
              <div className="min-w-0 flex-1" style={{ paddingLeft: `${(c.depth - 1) * 1.5}rem` }}>
                <div className="flex items-center gap-2">
                  <p className="truncate font-medium">{c.name}</p>
                  {!c.active && <Badge variant="secondary" className="rounded-full">Hidden</Badge>}
                </div>
                <p className="truncate text-xs text-muted-foreground">{c.label}</p>
              </div>
              <div className="hidden w-28 text-right text-sm sm:block">
                <p className="font-medium tabular-nums">{formatBps(c.commissionRateBps)}</p>
                <p className="text-xs text-muted-foreground">commission</p>
              </div>
              <div className="hidden w-28 text-right text-sm sm:block">
                <p className="font-medium tabular-nums">{c.returnWindowDays} days</p>
                <p className="text-xs text-muted-foreground">returns</p>
              </div>
              {canEdit && (
                <div className="flex w-20 justify-end gap-1">
                  {c.depth < MAX_DEPTH && c.active && (
                    <Button variant="ghost" size="icon-sm" aria-label={`Add inside ${c.name}`} onClick={() => setEditing({ parentId: c.id })}><Plus /></Button>
                  )}
                  <Button variant="ghost" size="icon-sm" aria-label={`Edit ${c.name}`} onClick={() => setEditing({ category: c })}><Pencil /></Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      </div>
      {editing && categories.data && (
        <CategoryDialog {...editing} categories={categories.data} range={range.data} onClose={() => setEditing(null)} />
      )}
    </>
  );
}
