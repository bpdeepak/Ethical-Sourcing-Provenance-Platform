const base =
  "inline-flex items-center justify-center gap-2 rounded-control font-medium whitespace-nowrap transition-[background-color,transform] duration-(--dur-fast) ease-(--ease) active:scale-[0.98] disabled:pointer-events-none disabled:opacity-50";

export const button = {
  primary: `${base} h-9 bg-accent px-4 text-on-accent hover:bg-accent/90`,
  secondary: `${base} h-9 px-4 shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted`,
  danger: `${base} h-9 px-4 text-negative shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted`,
  small: `${base} h-8 px-3 text-sm shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted`,
  smallDanger: `${base} h-8 px-3 text-sm text-negative shadow-[inset_0_0_0_1px_var(--hairline-strong)] hover:bg-muted`,
};

export const inputClass =
  "h-9 w-full rounded-control border border-hairline-strong bg-surface px-3 text-text outline-none focus:border-focus focus:ring-2 focus:ring-focus/25";

export const cardClass = "rounded-card border border-hairline bg-surface-raised shadow-card";
