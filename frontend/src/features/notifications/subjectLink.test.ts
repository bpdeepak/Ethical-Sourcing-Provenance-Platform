import { describe, expect, it } from "vitest";
import { subjectLink } from "./subjectLink";

describe("subjectLink", () => {
  it.each([
    ["SUPPLIER", "supplier", { to: "/my/profile" }],
    ["CERTIFICATE", "supplier", { to: "/my/certificates" }],
    ["SUPPLIER", "officer", null],
    ["CERTIFICATE", "officer", null],
    ["ALERT", "officer", { to: "/alerts/$alertId", params: { alertId: "a-1" } }],
    ["ALERT", "supplier", null],
    ["AUDIT", "auditor", null],
    ["SOMETHING_NEW", "supplier", null],
  ] as const)("%s for a %s", (subjectType, role, link) => {
    expect(subjectLink({ subjectType, subjectId: "a-1" }, [role])).toEqual(link);
  });
});
