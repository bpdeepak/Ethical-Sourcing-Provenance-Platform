import { expect, type Browser, type Page } from "@playwright/test";
type ColorScheme = "light" | "dark" | "no-preference" | null;

// Demo realm users (deploy/keycloak/realm-esp.json); the password is the realm's committed demo value.
const PASSWORD = "demo1234";

export const USERS = {
  officer: "officer@demo.esp",
  cotton: "supplier.cotton@demo.esp",
  spinning: "supplier.spinning@demo.esp",
  weaving: "supplier.weaving@demo.esp",
} as const;

/** Opens `path` in a fresh context (own Keycloak session) and signs in as `username`. */
export async function signedInPage(
  browser: Browser,
  username: string,
  path: string,
  colorScheme: ColorScheme = "light",
): Promise<Page> {
  const context = await browser.newContext({ colorScheme });
  const page = await context.newPage();
  await page.goto(path);
  await page.locator("#username").fill(username);
  await page.locator("#password").fill(PASSWORD);
  await page.locator("#kc-login").click();
  await expect(page.getByRole("button", { name: /Account menu/ })).toBeVisible();
  return page;
}
