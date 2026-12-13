const quantity = new Intl.NumberFormat("en", { maximumFractionDigits: 3 });
const when = new Intl.DateTimeFormat("en-GB", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});

const day = new Intl.DateTimeFormat("en-GB", { day: "numeric", month: "short", year: "numeric" });

/** yyyy-mm-dd as a calendar date; parsed as local noon so no timezone can shift the day. */
export const formatDate = (iso: string) => day.format(new Date(`${iso}T12:00:00`));

export const formatDay = (iso: string) => day.format(new Date(iso));

export const formatQuantity = (value: number, unit: string) => `${quantity.format(value)} ${unit}`;

/** COTTON -> Cotton; the one place material codes become display text. */
export function materialLabel(code: string) {
  const text = code.replaceAll("_", " ").toLowerCase();
  return text.charAt(0).toUpperCase() + text.slice(1);
}

export const shortId = (id: string) => id.slice(0, 8);

export const formatWhen = (iso: string) => when.format(new Date(iso));

/** Client-local hh:mm. */
export const formatClock = (date: Date) =>
  date.toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit", hour12: false });
