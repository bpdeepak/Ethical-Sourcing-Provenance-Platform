import {
  Building2,
  ClipboardCheck,
  FileCheck,
  GitMerge,
  History,
  Package,
  SlidersHorizontal,
  Sprout,
  TriangleAlert,
  UserRound,
  type LucideIcon,
} from "lucide-react";
import type { Role } from "@/auth/roles";

export type NavItem = {
  label: string;
  to:
    | "/suppliers"
    | "/assets"
    | "/alerts"
    | "/audits"
    | "/rules"
    | "/actions"
    | "/my/assets"
    | "/my/harvest"
    | "/my/transform"
    | "/my/profile"
    | "/my/certificates";
  Icon: LucideIcon;
};
export type NavGroup = {
  label: string;
  roles: Role[];
  /** Hidden from holders of this role, who reach the same page another way. */
  unless?: Role;
  items: NavItem[];
};

export const NAV: NavGroup[] = [
  {
    label: "Oversight",
    roles: ["auditor"],
    unless: "officer",
    items: [{ label: "My audits", to: "/audits", Icon: ClipboardCheck }],
  },
  {
    label: "Oversight",
    roles: ["officer", "auditor"],
    items: [{ label: "Suppliers", to: "/suppliers", Icon: Building2 }],
  },
  {
    label: "Oversight",
    roles: ["officer"],
    items: [
      { label: "Assets", to: "/assets", Icon: Package },
      { label: "Alerts", to: "/alerts", Icon: TriangleAlert },
      { label: "Audits", to: "/audits", Icon: ClipboardCheck },
      { label: "Rules", to: "/rules", Icon: SlidersHorizontal },
      { label: "Action log", to: "/actions", Icon: History },
    ],
  },
  {
    label: "My supply chain",
    roles: ["supplier"],
    items: [
      { label: "My assets", to: "/my/assets", Icon: Package },
      { label: "Record harvest", to: "/my/harvest", Icon: Sprout },
      { label: "Record transformation", to: "/my/transform", Icon: GitMerge },
      { label: "My profile", to: "/my/profile", Icon: UserRound },
      { label: "My certificates", to: "/my/certificates", Icon: FileCheck },
      { label: "My audits", to: "/audits", Icon: ClipboardCheck },
    ],
  },
];
