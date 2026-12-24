import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Browser, type Page } from "@playwright/test";
import { recordedAssetId, spunFrom, uniqueQuantity } from "./ledger";
import { signedInPage, signIn, USERS, type ColorScheme } from "./login";
import { waitUntilLive, watchStreams } from "./streams";
import { addFinding, ban, registerApproved, scheduleAudit, uniqueName } from "./suppliers";

const SHOT_DIR = "../docs/assets";

async function expectNoSeriousViolations(page: Page) {
  const { violations } = await new AxeBuilder({ page })
    .withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"])
    .analyze();
  const serious = violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  expect(
    serious.map(
      (v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).join(" | ")}`,
    ),
  ).toEqual([]);
}

/** The arrival message would cover part of the page. */
async function dismissArrival(page: Page) {
  const dismiss = page.getByRole("status").getByRole("button", { name: "Dismiss" });
  // It may have left by itself, which is just as good: only its absence matters.
  await dismiss.click({ timeout: 10_000 }).catch(() => {});
  await expect(dismiss).toBeHidden();
}

/** An officer's page after banning a new supplier, which raises an alert and a notification. */
async function officerWhoBanned(browser: Browser, supplier: string, colorScheme: ColorScheme) {
  const context = await browser.newContext({ colorScheme });
  const streams = watchStreams(context);
  const page = await context.newPage();
  await signIn(page, USERS.officer, "/suppliers");
  await waitUntilLive(streams);
  await registerApproved(page, supplier);
  await ban(page, "Certificate GOTS-4471 turned out to be forged");
  await dismissArrival(page);
  return page;
}

test.describe("officer screens", () => {
  test("asset detail", async ({ browser, colorScheme }) => {
    const page = await signedInPage(browser, USERS.officer, "/assets", colorScheme);
    await page.getByRole("link", { name: "Garment" }).first().click();
    await expect(page.getByRole("heading", { name: "Chain check passed" })).toBeVisible();
    await expect(page.getByRole("list", { name: "Trace" })).toBeVisible();
    await expectNoSeriousViolations(page);
    if (process.env.SAVE_SCREENSHOTS) {
      await page.setViewportSize({ width: 1280, height: 900 });
      await page.screenshot({
        path: `${SHOT_DIR}/2c-asset-${colorScheme}.png`,
        animations: "disabled",
      });
    }
    await page.context().close();
  });

  test("suppliers list", async ({ browser, colorScheme }) => {
    const page = await signedInPage(browser, USERS.officer, "/suppliers", colorScheme);
    await expect(page.getByRole("link", { name: "Green Valley Cotton Co-op" })).toBeVisible();
    await expectNoSeriousViolations(page);
    await page.context().close();
  });

  test("supplier detail", async ({ browser, colorScheme }) => {
    const page = await signedInPage(browser, USERS.officer, "/suppliers", colorScheme);
    await page.getByRole("link", { name: "Green Valley Cotton Co-op" }).click();
    await expect(
      page.getByRole("heading", { level: 1, name: "Green Valley Cotton Co-op" }),
    ).toBeVisible();
    await expect(page.getByText("Green Valley Farm").first()).toBeVisible();
    await expectNoSeriousViolations(page);
    await page.context().close();
  });

  test("alert detail", async ({ browser, colorScheme }) => {
    test.setTimeout(180_000);
    const name = uniqueName("Harbour Knitwear");
    const page = await officerWhoBanned(browser, name, colorScheme);
    await page.getByRole("link", { name: "Alerts for this supplier" }).click();
    await page.getByRole("link", { name: `${name} was banned` }).click();
    await expect(page.getByRole("heading", { name: "What happened" })).toBeVisible();
    await expect(page.getByRole("region", { name: "History" })).toContainText("Alert raised");
    await expectNoSeriousViolations(page);
    if (process.env.SAVE_SCREENSHOTS) {
      await page.setViewportSize({ width: 1280, height: 900 });
      await page.screenshot({
        path: `${SHOT_DIR}/3c-alert-${colorScheme}.png`,
        animations: "disabled",
      });
    }
    await page.context().close();
  });

  test("rules with the dialog open", async ({ browser, colorScheme }) => {
    const page = await signedInPage(browser, USERS.officer, "/rules", colorScheme);
    await page.getByRole("button", { name: "Edit Yield exceeds reference" }).click();
    await expect(page.getByRole("dialog", { name: "Edit rule" })).toBeVisible();
    await expectNoSeriousViolations(page);
    await page.context().close();
  });

  test("inbox", async ({ browser, colorScheme }) => {
    test.setTimeout(180_000);
    const name = uniqueName("Harbour Hosiery");
    const page = await officerWhoBanned(browser, name, colorScheme);
    await page.getByRole("link", { name: "Notifications" }).click();
    const inbox = page.getByRole("region", { name: "Inbox" });
    await expect(inbox.getByRole("listitem").filter({ hasText: name })).toBeVisible();
    await expect(page.getByLabel("Also send notifications by email")).toBeVisible();
    await expectNoSeriousViolations(page);
    await page.context().close();
  });
});

test.describe("auditor screens", () => {
  test("audit in progress", async ({ browser, colorScheme }) => {
    const officer = await signedInPage(browser, USERS.officer, "/suppliers");
    const name = uniqueName("Harbour Tannery");
    const supplierId = await registerApproved(officer, name);
    await scheduleAudit(officer, "Working conditions");
    await officer.context().close();

    const page = await signedInPage(
      browser,
      USERS.auditor,
      `/audits?supplierId=${supplierId}`,
      colorScheme,
    );
    await page.getByRole("link", { name: `Labour audit of ${name}` }).click();
    await page.getByRole("button", { name: "Start audit" }).click();
    await addFinding(page, "Critical", "The fire exit was locked during the shift.");
    await expect(page.getByRole("radio", { name: "Passed" })).toBeDisabled();
    await expectNoSeriousViolations(page);
    await page.context().close();
  });
});

test.describe("supplier screens", () => {
  test("record transformation: axe, then keyboard only to submit", async ({
    browser,
    colorScheme,
  }) => {
    // The spinner harvests its own cotton so the keyboard run has a batch to use on any rerun.
    const page = await signedInPage(browser, USERS.spinning, "/my/harvest", colorScheme);
    const kg = uniqueQuantity();
    await page.getByLabel("Material").fill("COTTON");
    await page.getByLabel("Quantity").fill(String(kg));
    await page.getByLabel("Site").selectOption({ label: "Deccan Spinning Mill" });
    await page.getByRole("button", { name: "Record harvest" }).click();
    const cottonId = await recordedAssetId(page, "Harvest recorded");

    await page.getByRole("link", { name: "Record transformation" }).first().click();
    await expect(
      page.getByRole("checkbox", { name: new RegExp(cottonId.slice(0, 8)) }),
    ).toBeVisible();
    await expectNoSeriousViolations(page);

    const tabTo = async (target: ReturnType<Page["locator"]>) => {
      for (let i = 0; i < 80; i++) {
        if (await target.evaluate((el) => el === document.activeElement)) return;
        await page.keyboard.press("Tab");
      }
      throw new Error("Tab never reached the control");
    };

    await tabTo(page.getByRole("checkbox", { name: new RegExp(cottonId.slice(0, 8)) }));
    await page.keyboard.press("Space");
    await tabTo(page.getByLabel("Site"));
    await page.keyboard.press("ArrowDown");
    await tabTo(page.getByRole("combobox", { name: "Material" }));
    await page.keyboard.type("YARN");
    await tabTo(page.getByRole("textbox", { name: "Quantity" }));
    await page.keyboard.type(String(spunFrom(kg)));
    const submit = page.getByRole("button", { name: "Record transformation" });
    await tabTo(submit);
    await expect(submit).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("heading", { name: "Transformation recorded" })).toBeVisible();
    await page.context().close();
  });
});
