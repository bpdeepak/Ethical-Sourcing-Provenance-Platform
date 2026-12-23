import type { Role } from "@/auth/roles";
import type { NotificationResponse } from "@/features/live/readStream";

export type SubjectLink =
  | { to: "/my/profile" | "/my/certificates" }
  | { to: "/alerts/$alertId"; params: { alertId: string } }
  | { to: "/audits/$auditId"; params: { auditId: string } };

/** The page a notification is about, or null when this reader has none. */
export function subjectLink(
  { subjectType, subjectId }: Pick<NotificationResponse, "subjectType" | "subjectId">,
  roles: Role[],
): SubjectLink | null {
  if (subjectType === "ALERT" && roles.includes("officer")) {
    return { to: "/alerts/$alertId", params: { alertId: subjectId } };
  }
  if (subjectType === "AUDIT") return { to: "/audits/$auditId", params: { auditId: subjectId } };
  if (!roles.includes("supplier")) return null;
  if (subjectType === "SUPPLIER") return { to: "/my/profile" };
  if (subjectType === "CERTIFICATE") return { to: "/my/certificates" };
  return null;
}
