import type { SiteKind } from "./model";

export type SiteDraft = { name: string; kind: SiteKind; latitude: string; longitude: string };
export type SiteErrors = Partial<Record<keyof SiteDraft, string>>;

// Mirrors SiteRequest: name 1-200, latitude -90..90, longitude -180..180, at most 6 decimals.
function coordinate(raw: string, label: string, limit: number): string | undefined {
  const text = raw.trim();
  if (!/^-?\d+(\.\d+)?$/.test(text)) return `${label} must be a number`;
  if (/\.\d{7,}$/.test(text)) return `${label} can have at most 6 decimals`;
  if (Math.abs(Number(text)) > limit) return `${label} must be between -${limit} and ${limit}`;
  return undefined;
}

export function validateSite(d: SiteDraft): SiteErrors {
  const errors: SiteErrors = {
    latitude: coordinate(d.latitude, "Latitude", 90),
    longitude: coordinate(d.longitude, "Longitude", 180),
  };
  if (d.name.trim().length === 0 || d.name.length > 200) {
    errors.name = "Give a name of 1 to 200 characters";
  }
  return Object.fromEntries(Object.entries(errors).filter(([, v]) => v)) as SiteErrors;
}
