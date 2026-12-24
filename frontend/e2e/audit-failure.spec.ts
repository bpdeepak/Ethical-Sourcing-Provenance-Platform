import { expect, test, type Page } from "@playwright/test";
import { signedInPage, signIn, USERS } from "./login";
import { waitUntilLive, watchStreams } from "./streams";
import { addFinding, registerApproved, scheduleAudit, uniqueName } from "./suppliers";

/** The short message that appears when a notification arrives. */
const arrival = (page: Page, text: string) => page.getByRole("status").filter({ hasText: text });

/** Counts document loads from now on, to prove that a page changed by itself. */
function watchLoads(page: Page) {
  const seen = { loads: 0 };
  page.on("load", () => seen.loads++);
  return seen;
}

test("an auditor fails an audit, and the officer sees the ban live and works the alert", async ({
  browser,
}) => {
  const name = uniqueName("Hillside Dye Works");
  const auditLink = { name: `Labour audit of ${name}` };

  test.setTimeout(180_000);
  const officerContext = await browser.newContext();
  const officerStreams = watchStreams(officerContext);
  const officer = await officerContext.newPage();
  await signIn(officer, USERS.officer, "/suppliers");
  await waitUntilLive(officerStreams);
  const supplierId = await registerApproved(officer, name);

  const auditorContext = await browser.newContext();
  const auditorStreams = watchStreams(auditorContext);
  const auditor = await auditorContext.newPage();

  await test.step("The auditor sees the new audit arrive without a reload", async () => {
    await signIn(auditor, USERS.auditor, `/audits?supplierId=${supplierId}`);
    await expect(auditor.getByText("No audits match these filters.")).toBeVisible();
    await waitUntilLive(auditorStreams);
    const auditorPage = watchLoads(auditor);

    await scheduleAudit(officer, "Working hours and wages");
    await expect(arrival(auditor, "Audit assigned to you")).toBeVisible();
    await expect(auditor.getByRole("link", auditLink)).toBeVisible();
    expect(auditorPage.loads).toBe(0);
  });

  await officer.getByRole("link", { name: "Alerts for this supplier" }).click();
  await expect(officer.getByRole("heading", { level: 1, name: "Alerts" })).toBeVisible();
  await expect(officer.getByRole("link", { name: new RegExp(name) })).toHaveCount(0);
  const officerPage = watchLoads(officer);

  await test.step("The auditor records two findings and closes the audit as failed", async () => {
    await auditor.getByRole("link", auditLink).click();
    await auditor.getByRole("button", { name: "Start audit" }).click();
    await addFinding(auditor, "Critical", "Two workers were under the legal age.");
    await addFinding(auditor, "Major", "Overtime was not paid in October.");
    await expect(auditor.getByRole("radio", { name: "Passed" })).toBeDisabled();
    await auditor.getByRole("radio", { name: "Failed" }).check();
    await auditor.getByLabel("Summary").fill("Child labour and unpaid overtime.");
    await auditor.getByRole("button", { name: "Close audit" }).click();
    await auditor.getByRole("dialog").getByRole("button", { name: "Close as failed" }).click();
    await expect(auditor.getByRole("region", { name: "Summary" })).toBeVisible();
    await expect(auditor.getByText("Failed", { exact: true })).toBeVisible();
  });

  await test.step("The officer's open page shows the new alerts without a reload", async () => {
    await expect(
      officer.getByRole("link", { name: `${name} trust score fell below 50` }),
    ).toBeVisible();
    await expect(officer.getByRole("link", { name: `${name} was banned` })).toBeVisible();
    expect(officerPage.loads).toBe(0);
  });

  await test.step("The officer acknowledges and resolves the ban alert", async () => {
    await officer.getByRole("link", { name: `${name} was banned` }).click();
    await officer.getByRole("button", { name: "Acknowledge" }).click();
    await expect(officer.getByText("Acknowledged", { exact: true }).first()).toBeVisible();
    await officer.getByLabel("Note").fill("Purchase orders are on hold.");
    await officer.getByRole("button", { name: "Resolve" }).click();
    await expect(officer.getByRole("heading", { name: "Decision" })).toBeVisible();

    const history = officer.getByRole("region", { name: "History" }).getByRole("listitem");
    for (const action of ["Acknowledged", "Resolved"]) {
      await expect(history.filter({ hasText: action })).toContainText("Olivia Officer");
    }
  });

  await test.step("The supplier is banned", async () => {
    await officer.getByRole("link", { name: supplierId }).click();
    await expect(officer.getByText(/^Banned: /)).toBeVisible();
    await expect(officer.getByRole("button", { name: "Reinstate" })).toBeVisible();
  });

  await officerContext.close();
  await auditorContext.close();
});

test("two tabs share one stream, and the second takes over when the first closes", async ({
  browser,
}) => {
  const officer = await signedInPage(browser, USERS.officer, "/suppliers");
  const context = await browser.newContext();
  const streams = watchStreams(context);

  const first = await context.newPage();
  await signIn(first, USERS.auditor, "/audits");
  await waitUntilLive(streams);

  const second = await context.newPage();
  await second.goto("/notifications");
  await expect(second.getByRole("heading", { level: 1, name: "Notifications" })).toBeVisible();
  const tabsOnLock = () =>
    second.evaluate(async () => {
      const { held = [], pending = [] } = await navigator.locks.query();
      const ours = (locks: LockInfo[]) =>
        locks.filter((l) => l.name?.startsWith("esp-stream:")).length;
      return { held: ours(held), pending: ours(pending) };
    });
  await expect.poll(tabsOnLock).toEqual({ held: 1, pending: 1 });

  const before = await registerApproved(officer, uniqueName("Riverbend Mills"));
  await scheduleAudit(officer, "Working hours");
  for (const tab of [first, second]) {
    await expect(arrival(tab, `audit of supplier ${before}`)).toBeVisible();
  }
  expect(streams.requests).toEqual([first]);

  await first.close();
  await expect.poll(() => streams.opened).toBe(2);
  expect(streams.requests).toEqual([first, second]);
  expect(await tabsOnLock()).toEqual({ held: 1, pending: 0 });

  // Only the second tab's own stream can bring this one.
  const after = await registerApproved(officer, uniqueName("Lakeside Knits"));
  await scheduleAudit(officer, "Working hours");
  await expect(arrival(second, `audit of supplier ${after}`)).toBeVisible();
  expect(streams.requests).toEqual([first, second]);

  await context.close();
  await officer.context().close();
});

test("a supplier sees its open audit but not the findings", async ({ browser }) => {
  // Read only: this is the seeded audit.
  const page = await signedInPage(browser, USERS.spinning, "/audits");
  await page.getByRole("link", { name: "Labour audit of Deccan Spinning Mills" }).first().click();
  await expect(page.getByText("Spinning mill labour practices")).toBeVisible();
  await expect(page.getByText("Findings are shown once the audit is closed.")).toBeVisible();
  await expect(page.getByText(/\d+ findings?/)).toHaveCount(0);
  await expect(page.getByRole("button", { name: /Start audit|Cancel audit/ })).toHaveCount(0);
  await page.context().close();
});
