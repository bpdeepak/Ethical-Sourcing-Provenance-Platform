import { expect, test } from "@playwright/test";
import {
  formatKg,
  openAsset,
  recordedAssetId,
  recordHarvest,
  spunFrom,
  uniqueQuantity,
} from "./ledger";
import { signedInPage, USERS } from "./login";

test("cotton is harvested, spun into yarn, shipped on, and the officer traces it back", async ({
  browser,
}) => {
  const cottonKg = uniqueQuantity();
  const yarnKg = spunFrom(cottonKg);
  let cottonId = "";
  let yarnId = "";

  await test.step("SUP-001 records cotton at Green Valley Farm and ships it to Deccan", async () => {
    const page = await signedInPage(browser, USERS.cotton, "/my/assets");
    cottonId = await recordHarvest(page, "COTTON", cottonKg, "Green Valley Farm");
    await page.getByRole("link", { name: "Open asset" }).click();
    await page.getByRole("button", { name: "Ship", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("Ship to").selectOption({ label: "Deccan Spinning Mills" });
    await dialog.getByLabel("Site").selectOption({ label: "Green Valley Farm" });
    await dialog.getByRole("button", { name: "Ship", exact: true }).click();
    await expect(dialog).toBeHidden();
    await expect(page.getByText("In transit").first()).toBeVisible();
    await page.context().close();
  });

  await test.step("SUP-002 receives the cotton, spins yarn and ships it to Coastal Weavers", async () => {
    const page = await signedInPage(browser, USERS.spinning, `/assets/${cottonId}`);
    await page.getByRole("button", { name: "Receive" }).click();
    const receive = page.getByRole("dialog");
    await receive.getByLabel("Site").selectOption({ label: "Deccan Spinning Mill" });
    await receive.getByRole("button", { name: "Receive", exact: true }).click();
    await expect(receive).toBeHidden();
    await expect(page.getByRole("button", { name: "Ship", exact: true })).toBeVisible();

    await page.getByRole("link", { name: "Record transformation" }).first().click();
    await page.getByRole("checkbox", { name: new RegExp(cottonId.slice(0, 8)) }).check();
    await page.getByLabel("Site").selectOption({ label: "Deccan Spinning Mill" });
    await page.getByRole("combobox", { name: "Material" }).fill("YARN");
    await page.getByRole("textbox", { name: "Quantity" }).fill(String(yarnKg));
    await page.getByRole("button", { name: "Record transformation" }).click();
    yarnId = await recordedAssetId(page, "Transformation recorded");

    await page.getByRole("link", { name: "Open asset" }).click();
    await page.getByRole("button", { name: "Ship", exact: true }).click();
    const ship = page.getByRole("dialog");
    await ship.getByLabel("Ship to").selectOption({ label: "Coastal Weavers" });
    await ship.getByLabel("Site").selectOption({ label: "Deccan Spinning Mill" });
    await ship.getByRole("button", { name: "Ship", exact: true }).click();
    await expect(ship).toBeHidden();
    await page.context().close();
  });

  await test.step("SUP-003 receives the yarn", async () => {
    const page = await signedInPage(browser, USERS.weaving, `/assets/${yarnId}`);
    await page.getByRole("button", { name: "Receive" }).click();
    const receive = page.getByRole("dialog");
    await receive.getByLabel("Site").selectOption({ label: "Coastal Weaving Mill" });
    await receive.getByRole("button", { name: "Receive", exact: true }).click();
    await expect(receive).toBeHidden();
    await expect(page.getByRole("button", { name: "Ship", exact: true })).toBeVisible();
    await page.context().close();
  });

  await test.step("The officer sees an intact chain and the cotton's origin", async () => {
    const page = await signedInPage(browser, USERS.officer, "/assets");
    await openAsset(page, yarnId);
    await expect(page.getByText(formatKg(yarnKg)).first()).toBeVisible();
    await expect(page.getByRole("heading", { name: "Chain check passed" })).toBeVisible();

    const origin = page.getByRole("list", { name: "Trace" }).getByRole("listitem").filter({
      hasText: "Where it started",
    });
    await expect(origin).toContainText("Green Valley Farm");
    await expect(origin).toContainText("Cotton");
    await expect(origin).toContainText(formatKg(cottonKg));
    await page.context().close();
  });
});
