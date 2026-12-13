export type AppConfig = { authority: string; clientId: string; apiBase: string };

declare global {
  interface Window {
    __ESP_CONFIG__?: Partial<AppConfig>;
  }
}

const KEYS: (keyof AppConfig)[] = ["authority", "clientId", "apiBase"];

export function loadConfig(): AppConfig {
  const raw = window.__ESP_CONFIG__;
  if (!raw) {
    throw new Error("App config is missing: /config.js did not set window.__ESP_CONFIG__.");
  }
  for (const key of KEYS) {
    if (!raw[key]) {
      throw new Error(`App config is missing "${key}" in window.__ESP_CONFIG__ (see /config.js).`);
    }
  }
  return { authority: raw.authority!, clientId: raw.clientId!, apiBase: raw.apiBase! };
}
