type Waiting = { name: string; grant: () => Promise<void> };

/** In-memory navigator.locks: exclusive locks, granted in order, cancellable while waiting. */
export function installFakeLocks() {
  const held = new Set<string>();
  const waiting: Waiting[] = [];

  function grantNext(name: string) {
    const index = waiting.findIndex((w) => w.name === name);
    if (held.has(name) || index < 0) return;
    held.add(name);
    void waiting.splice(index, 1)[0]!.grant();
  }

  function request(
    name: string,
    { signal }: { signal: AbortSignal },
    callback: () => Promise<unknown>,
  ) {
    return new Promise((resolve, reject) => {
      if (signal.aborted) return reject(signal.reason);
      const entry: Waiting = {
        name,
        grant: async () => {
          signal.removeEventListener("abort", cancel);
          await callback().then(resolve, reject);
          held.delete(name);
          grantNext(name);
        },
      };
      const cancel = () => {
        waiting.splice(waiting.indexOf(entry), 1);
        reject(signal.reason);
      };
      signal.addEventListener("abort", cancel, { once: true });
      waiting.push(entry);
      // Browsers grant asynchronously, so a request can be aborted before its callback runs.
      queueMicrotask(() => grantNext(name));
    });
  }

  const original = Object.getOwnPropertyDescriptor(navigator, "locks")!;
  Object.defineProperty(navigator, "locks", { configurable: true, value: { request } });
  return {
    held,
    waiting,
    restore: () => Object.defineProperty(navigator, "locks", original),
  };
}
