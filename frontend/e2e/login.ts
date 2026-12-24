import { expect, type Browser, type Page } from "@playwright/test";
export type ColorScheme = "light" | "dark" | "no-preference" | null;

// Demo realm users (deploy/keycloak/realm-esp.json); the password is the realm's committed demo value.
const PASSWORD = "demo1234";

export const USERS = {
  officer: "officer@demo.esp",
  cotton: "supplier.cotton@demo.esp",
  spinning: "supplier.spinning@demo.esp",
  weaving: "supplier.weaving@demo.esp",
  auditor: "auditor@demo.esp",
} as const;

/** Opens `path` and signs in as `username` on the Keycloak page it redirects to. */
export async function signIn(page: Page, username: string, path: string) {
  await page.goto(path);
  await page.locator("#username").fill(username);
  await page.locator("#password").fill(PASSWORD);
  await page.locator("#kc-login").click();
  await expect(page.getByRole("button", { name: /Account menu/ })).toBeVisible();
}

/** Opens `path` in a fresh context (own Keycloak session) and signs in as `username`. */
export async function signedInPage(
  browser: Browser,
  username: string,
  path: string,
  colorScheme: ColorScheme = "light",
): Promise<Page> {
  const context = await browser.newContext({ colorScheme });
  const page = await context.newPage();
  await signIn(page, username, path);
  return page;
}
