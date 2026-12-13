import { Building2, Package, type LucideIcon } from "lucide-react";
import type { Role } from "@/auth/roles";

export type NavItem = {
  label: string;
  to: "/suppliers" | "/assets" | "/my/assets";
  Icon: LucideIcon;
};
export type NavGroup = { label: string; roles: Role[]; items: NavItem[] };

// Tasks 11-12 add their routes here as they land.
export const NAV: NavGroup[] = [
  {
    label: "Oversight",
    roles: ["officer", "auditor"],
    items: [{ label: "Suppliers", to: "/suppliers", Icon: Building2 }],
  },
  {
    label: "Oversight",
    roles: ["officer"],
    items: [{ label: "Assets", to: "/assets", Icon: Package }],
  },
  {
    label: "My supply chain",
    roles: ["supplier"],
    items: [{ label: "My assets", to: "/my/assets", Icon: Package }],
  },
];
