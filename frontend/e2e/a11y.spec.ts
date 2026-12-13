import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { recordedAssetId, uniqueQuantity } from "./ledger";
import { signedInPage, USERS } from "./login";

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
    await page.keyboard.type(String(kg - 1));
    const submit = page.getByRole("button", { name: "Record transformation" });
    await tabTo(submit);
    await expect(submit).toBeFocused();
    await page.keyboard.press("Enter");
    await expect(page.getByRole("heading", { name: "Transformation recorded" })).toBeVisible();
    await page.context().close();
  });
});
