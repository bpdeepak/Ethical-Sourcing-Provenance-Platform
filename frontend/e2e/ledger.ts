import { expect, type Page } from "@playwright/test";

/** Distinct per run so reruns never collide with the seed data or earlier runs. */
export function uniqueQuantity() {
  return 10_000 + (Date.now() % 900_000);
}

/** Yarn a mill may report for this much cotton; more raises an alert and costs the demo mill trust. */
export const spunFrom = (cottonKg: number) => Math.floor(cottonKg * 0.9);

export const formatKg = (n: number) => `${n.toLocaleString("en")} kg`;

/** Records a harvest through the form and returns the new asset's full id. */
export async function recordHarvest(page: Page, material: string, quantity: number, site: string) {
  await page.getByRole("link", { name: "Record harvest" }).first().click();
  await page.getByLabel("Material").fill(material);
  await page.getByLabel("Quantity").fill(String(quantity));
  await page.getByLabel("Site").selectOption({ label: site });
  await page.getByRole("button", { name: "Record harvest" }).click();
  return recordedAssetId(page, "Harvest recorded");
}

/** Reads the first output's full id from the "Open asset" link once the success card shows. */
export async function recordedAssetId(page: Page, title: string) {
  await expect(page.getByRole("heading", { name: title })).toBeVisible();
  const href = await page.getByRole("link", { name: "Open asset" }).getAttribute("href");
  const id = href?.split("/").pop();
  expect(id).toMatch(/^[0-9a-f-]{36}$/);
  return id!;
}

export async function openAsset(page: Page, id: string) {
  await page.goto(`/assets/${id}`);
  await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
}
