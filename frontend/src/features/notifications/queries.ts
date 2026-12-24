import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { notificationApi } from "@/api/client";
import type { components } from "@/api/notification";
import { announceRead } from "@/features/live/liveStream";

export const INBOX_PAGE_SIZE = 20;

export type Preference = components["schemas"]["PreferenceBody"];

export function useInbox(unread: boolean, page: number) {
  return useQuery({
    queryKey: ["notifications", { unread, page }],
    placeholderData: (previous) => previous,
    queryFn: async () => {
      const { data } = await notificationApi.GET("/api/notifications", {
        params: { query: { unread: unread || undefined, page, size: INBOX_PAGE_SIZE } },
      });
      if (!data) throw new Error("Empty notification list");
      return data;
    },
  });
}

export function useUnreadCount() {
  return useQuery({
    queryKey: ["unread"],
    queryFn: async () => {
      const { data } = await notificationApi.GET("/api/notifications/unread-count");
      if (!data) throw new Error("Empty unread count");
      return data;
    },
  });
}

/** Refreshes this tab and tells the others; `announceRead` does not come back to the sender. */
function useAfterRead() {
  const queryClient = useQueryClient();
  return () => {
    announceRead();
    void queryClient.invalidateQueries({ queryKey: ["notifications"] });
    void queryClient.invalidateQueries({ queryKey: ["unread"] });
  };
}

export function useMarkRead() {
  return useMutation({
    mutationFn: async (id: string) => {
      await notificationApi.POST("/api/notifications/{id}/read", { params: { path: { id } } });
    },
    onSuccess: useAfterRead(),
  });
}

export function useMarkAllRead() {
  return useMutation({
    mutationFn: async (before: string) => {
      await notificationApi.POST("/api/notifications/read-all", { body: { before } });
    },
    onSuccess: useAfterRead(),
  });
}

export function usePreferences() {
  return useQuery({
    queryKey: ["preferences"],
    queryFn: async () => {
      const { data } = await notificationApi.GET("/api/notifications/preferences");
      if (!data) throw new Error("Empty preferences");
      return data;
    },
  });
}

export function useSavePreferences() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: async (body: Preference) => {
      const { data } = await notificationApi.PUT("/api/notifications/preferences", { body });
      if (!data) throw new Error("Empty preferences");
      return data;
    },
    onSuccess: (saved) => queryClient.setQueryData(["preferences"], saved),
  });
}
