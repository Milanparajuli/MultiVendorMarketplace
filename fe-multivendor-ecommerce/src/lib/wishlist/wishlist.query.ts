import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { usePathname, useRouter } from "next/navigation";
import { publicRoutePath } from "@/config/route-paths";
import { apiRequest } from "@/lib/api-request";
import { useAuth } from "@/providers/auth-context";
import { wishlistAPI } from "./wishlist";

const IDS_KEY = [wishlistAPI.getIds.actionName];

/** Saved product ids as a set, to mark hearts while browsing; empty for visitors. */
export function useWishlistIds() {
  const { status } = useAuth();
  return useQuery({
    queryKey: IDS_KEY,
    queryFn: () => apiRequest<string[]>({ apiDetails: wishlistAPI.getIds }),
    select: (res) => new Set(res.data),
    enabled: status === "authenticated",
    staleTime: 60_000,
  });
}

/** Save or unsave; a visitor is asked to sign in first and comes back here. The heart changes at once. */
export function useToggleWishlist() {
  const { status } = useAuth();
  const router = useRouter();
  const pathname = usePathname();
  const queryClient = useQueryClient();
  const mutation = useMutation({
    mutationFn: ({ productId, saved }: { productId: string; saved: boolean }) =>
      apiRequest({ apiDetails: saved ? wishlistAPI.remove : wishlistAPI.add, pathParams: { productId } }),
    onMutate: async ({ productId, saved }) => {
      await queryClient.cancelQueries({ queryKey: IDS_KEY });
      const before = queryClient.getQueryData<{ data: string[] }>(IDS_KEY);
      if (before) queryClient.setQueryData(IDS_KEY, { ...before, data: saved ? before.data.filter((id) => id !== productId) : [productId, ...before.data] });
      return { before };
    },
    onError: (_e, _v, context) => context?.before && queryClient.setQueryData(IDS_KEY, context.before),
    onSettled: () => Promise.all([queryClient.invalidateQueries({ queryKey: IDS_KEY }), queryClient.invalidateQueries({ queryKey: [wishlistAPI.getList.actionName] })]),
  });
  return {
    isPending: mutation.isPending,
    toggle: (productId: string, saved: boolean) => {
      if (status !== "authenticated") {
        router.push(`${publicRoutePath.login}?callbackUrl=${encodeURIComponent(pathname)}`);
        return;
      }
      mutation.mutate({ productId, saved });
    },
  };
}
