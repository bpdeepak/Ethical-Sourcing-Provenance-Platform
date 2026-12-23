import { useQuery } from "@tanstack/react-query";
import { notificationApi } from "@/api/client";

// shortcut: one page of history, add paging if a subject collects more entries than this
export const HISTORY_SIZE = 50;

export function useHistory(subjectType: string, subjectId: string, enabled: boolean) {
  return useQuery({
    queryKey: ["actions", { subjectType, subjectId }],
    enabled,
    // Entries arrive through Kafka a moment after the action.
    refetchInterval: 5000,
    queryFn: async () => {
      const { data } = await notificationApi.GET("/api/actions", {
        params: { query: { subjectType, subjectId, page: 0, size: HISTORY_SIZE } },
      });
      if (!data) throw new Error("Empty action list");
      return data;
    },
  });
}
