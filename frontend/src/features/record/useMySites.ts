import { useSession } from "@/auth/useSession";
import { useSupplier } from "@/features/suppliers/queries";

/** The signed-in supplier's own sites, the only ones the API lets them record at. */
export function useMySites() {
  const { user } = useSession();
  const { data } = useSupplier(user.supplierId ?? undefined);
  return data?.sites ?? [];
}
