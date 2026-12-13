export const UNITS = ["kg", "g", "t", "m", "m2", "l", "pcs"] as const;

/** Mirrors the server's material code rule so mistakes show before a round trip. */
export const normaliseMaterial = (text: string) => text.trim().toUpperCase();
const MATERIAL = /^[A-Z][A-Z_]{1,31}$/;

export function materialError(text: string): string | undefined {
  return MATERIAL.test(normaliseMaterial(text))
    ? undefined
    : "Use 2 to 32 letters or underscores, such as COTTON";
}

export function quantityError(text: string): string | undefined {
  const n = Number(text);
  return text.trim() !== "" && Number.isFinite(n) && n > 0 ? undefined : "Enter a quantity above 0";
}
