import { useMutation, useQueryClient } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import type { Category } from "../../_schema/admin-shared.schema";
import { adminSharedAPI } from "../../_service/admin-shared.api";
import { categoryAPI } from "./category.api";

interface CategoryBody {
  parentId?: string | null;
  name: string;
  commissionRateBps: number;
  returnWindowDays: number;
  active?: boolean;
}

/** Creates when categoryId is absent, else updates (the parent cannot change). */
export const useSaveCategory = (categoryId?: string) => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: CategoryBody) =>
      categoryId
        ? apiRequest<Category>({ apiDetails: categoryAPI.updateCategory, pathParams: { categoryId }, body })
        : apiRequest<Category>({ apiDetails: categoryAPI.createCategory, body }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: [adminSharedAPI.getCategories.actionName] }),
  });
};
