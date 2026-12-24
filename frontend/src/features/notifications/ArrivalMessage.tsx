import { Link } from "@tanstack/react-router";
import { Bell, X } from "lucide-react";
import { useEffect, useEffectEvent, useState } from "react";
import { useSession } from "@/auth/useSession";
import type { NotificationResponse } from "@/features/live/readStream";
import { useLiveEvent } from "@/features/live/useLiveEvent";
import { cardClass } from "@/ui/controls";
import { useMarkRead } from "./queries";
import { subjectLink } from "./subjectLink";

const SHOWN_MS = 6_000;

export function ArrivalMessage() {
  const [arrival, setArrival] = useState<NotificationResponse>();
  const markRead = useMarkRead();
  useLiveEvent((event) => {
    if (event.type === "notification" && document.visibilityState === "visible") {
      setArrival(event.notification);
    }
  });

  // The region stays mounted, or screen readers miss what is put into it.
  return (
    <div role="status" className="fixed right-6 bottom-6 z-10 w-86 max-w-[calc(100vw-3rem)]">
      {arrival && (
        <Message
          key={arrival.id}
          notification={arrival}
          onOpen={() => markRead.mutate(arrival.id)}
          onClose={() => setArrival(undefined)}
        />
      )}
    </div>
  );
}

type Props = { notification: NotificationResponse; onOpen: () => void; onClose: () => void };

function Message({ notification, onOpen, onClose }: Props) {
  const { roles } = useSession().user;
  const link = subjectLink(notification, roles);
  const [hovered, setHovered] = useState(false);
  const [focused, setFocused] = useState(false);
  const close = useEffectEvent(onClose);

  // The full time starts again after a pause, and for each newer arrival.
  useEffect(() => {
    if (hovered || focused) return;
    const timer = setTimeout(() => close(), SHOWN_MS);
    return () => clearTimeout(timer);
  }, [notification, hovered, focused]);

  return (
    <div
      className={`${cardClass} flex items-start gap-3 p-4`}
      onMouseEnter={() => setHovered(true)}
      onMouseLeave={() => setHovered(false)}
      onFocus={() => setFocused(true)}
      onBlur={(e) => {
        if (!e.currentTarget.contains(e.relatedTarget)) setFocused(false);
      }}
    >
      <Bell className="mt-0.5 size-4 shrink-0 text-accent" strokeWidth={1.5} aria-hidden="true" />
      <div className="min-w-0 flex-1 text-sm">
        <p className="font-medium">{notification.title}</p>
        <p className="mt-1 text-text-2">{notification.body}</p>
        {link && (
          <Link
            {...link}
            className="mt-2 inline-block font-medium text-accent hover:underline"
            onClick={() => {
              onOpen();
              onClose();
            }}
          >
            Open
          </Link>
        )}
      </div>
      <button
        type="button"
        aria-label="Dismiss"
        onClick={onClose}
        className="inline-flex size-8 shrink-0 items-center justify-center rounded-control text-text-2 hover:bg-muted hover:text-text"
      >
        <X className="size-4" strokeWidth={1.5} aria-hidden="true" />
      </button>
    </div>
  );
}
