import type { Role } from "@/auth/roles";
import type { NotificationResponse } from "@/features/live/readStream";

export type SubjectLink = { to: "/my/profile" | "/my/certificates" };

/** The page a notification is about, or null when this reader has none. */
export function subjectLink(
  { subjectType }: Pick<NotificationResponse, "subjectType">,
  roles: Role[],
): SubjectLink | null {
  if (!roles.includes("supplier")) return null;
  if (subjectType === "SUPPLIER") return { to: "/my/profile" };
  if (subjectType === "CERTIFICATE") return { to: "/my/certificates" };
  return null;
}
