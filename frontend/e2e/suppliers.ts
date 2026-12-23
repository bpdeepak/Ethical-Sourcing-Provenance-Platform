import { expect, type Page } from "@playwright/test";

/** Distinct per run so reruns never collide with the seed data or earlier runs. */
export const uniqueName = (name: string) => `${name} ${Date.now().toString(36)}`;

/** An officer registers and approves a supplier; leaves its page open and returns its id. */
export async function registerApproved(page: Page, name: string) {
  // By link, because every page load opens a live stream and a user may hold only a few.
  await page.getByRole("link", { name: "Suppliers", exact: true }).first().click();
  await page.getByRole("button", { name: "Register supplier" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Name").fill(name);
  await dialog.getByLabel("Country").fill("IN");
  await dialog.getByLabel("Contact email").fill("owner@example.com");
  await dialog.getByRole("button", { name: "Register", exact: true }).click();
  await expect(dialog).toBeHidden();

  await page.getByRole("searchbox", { name: "Search suppliers" }).fill(name);
  await page.getByRole("link", { name, exact: true }).click();
  await expect(page.getByRole("heading", { level: 1, name })).toBeVisible();
  await page.getByRole("button", { name: "Approve" }).click();
  await expect(page.getByRole("button", { name: "Ban supplier" })).toBeVisible();
  const id = new URL(page.url()).pathname.split("/").pop();
  expect(id).toMatch(/^SUP-\d+$/);
  return id!;
}

/** From the supplier's page: schedules a LABOUR audit for the demo auditor. */
export async function scheduleAudit(page: Page, scope: string) {
  await page.getByRole("button", { name: "Schedule audit" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Standard").fill("LABOUR");
  await dialog.getByLabel("Scope").fill(scope);
  await dialog.getByLabel("Auditor").selectOption({ label: "Alex Auditor" });
  const due = new Date(Date.now() + 14 * 86_400_000).toISOString().slice(0, 10);
  await dialog.getByLabel("Due date").fill(due);
  const submit = dialog.getByRole("button", { name: "Schedule", exact: true });
  // Compliance learns of a new supplier from an event, so the first tries may be refused.
  await expect(async () => {
    if (await dialog.isVisible()) await submit.click({ timeout: 2_000 });
    await expect(dialog).toBeHidden({ timeout: 2_000 });
  }).toPass({ timeout: 30_000 });
}

/** From the supplier's page: bans it, which raises a critical alert. */
export async function ban(page: Page, reason: string) {
  await page.getByRole("button", { name: "Ban supplier" }).click();
  const dialog = page.getByRole("dialog");
  await dialog.getByLabel("Reason").fill(reason);
  await dialog.getByRole("button", { name: "Confirm" }).click();
  await expect(dialog).toBeHidden();
  await expect(page.getByText(`Banned: ${reason}`)).toBeVisible();
}

/** The assigned auditor records one finding on an audit in progress. */
export async function addFinding(page: Page, severity: "Critical" | "Major", text: string) {
  await page.getByLabel("Severity").selectOption({ label: severity });
  await page.getByLabel("What you found").fill(text);
  await page.getByRole("button", { name: "Add finding" }).click();
  await expect(page.getByRole("button", { name: `Remove finding: ${text}` })).toBeVisible();
}
