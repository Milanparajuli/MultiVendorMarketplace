import { useQuery } from "@tanstack/react-query";
import { apiRequest } from "@/lib/api-request";
import { labelCategories, type PublicCategory, publicCategoryAPI } from "./categories";

/** Changes rarely: kept for ten minutes. */
export const usePublicCategories = () =>
  useQuery({
    queryKey: [publicCategoryAPI.getCategories.actionName],
    queryFn: () => apiRequest<PublicCategory[]>({ apiDetails: publicCategoryAPI.getCategories }),
    select: (res) => labelCategories(res.data),
    staleTime: 10 * 60_000,
  });
