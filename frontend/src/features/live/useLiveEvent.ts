import { useEffect, useEffectEvent } from "react";
import type { LiveEvent } from "./readStream";

const handlers = new Set<(event: LiveEvent) => void>();

export function emitLiveEvent(event: LiveEvent) {
  handlers.forEach((handler) => handler(event));
}

/** Calls the handler for every live event while the component is mounted. */
export function useLiveEvent(handler: (event: LiveEvent) => void) {
  const onLiveEvent = useEffectEvent(handler);
  useEffect(() => {
    const listener = (event: LiveEvent) => onLiveEvent(event);
    handlers.add(listener);
    return () => void handlers.delete(listener);
  }, []);
}
