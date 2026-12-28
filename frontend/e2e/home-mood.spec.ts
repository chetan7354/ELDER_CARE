import { expect, Page, test } from "@playwright/test";

const run = Date.now().toString().slice(-7);
const PASSWORD = "Correct-Horse-42";

async function register(page: Page, name: string, email: string) {
  await page.goto("/register");
  await page.getByLabel("Your full name", { exact: true }).fill(name);
  await page.getByLabel("Email", { exact: true }).fill(email);
  await page.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page).toHaveURL(/\/home$/);
}

test("an adult agrees, checks in, is offered real help, and can erase everything", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await register(page, "Priya Sharma", `priya${run}@example.com`);
  await expect(page.getByRole("heading", { name: /^Good (morning|afternoon|evening), Priya$/ })).toBeVisible();

  // Nothing can be saved before the person says they are an adult and agrees.
  await expect(page.getByRole("radio", { name: "Happy" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Start" })).toBeDisabled();
  await page.getByLabel("I am 18 or older, and I agree to this").check();
  await page.getByRole("button", { name: "Start" }).click();

  await page.getByRole("radio", { name: "Stressed" }).check();
  await page.getByLabel(/Anything you want to note/).fill("Long day at work");
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByTestId("mood-today")).toContainText("Stressed");
  await expect(page.getByTestId("crisis-card")).toHaveCount(0);

  // A note about ending one's life gets people to call, not the usual thank-you.
  await page.getByRole("button", { name: "Check in again" }).click();
  await page.getByRole("radio", { name: "Sad" }).check();
  await page.getByLabel(/Anything you want to note/).fill("mar jana chahti hoon");
  await page.getByRole("button", { name: "Save" }).click();
  const crisis = page.getByTestId("crisis-card");
  await expect(crisis).toBeVisible();
  await expect(crisis.locator('a[href="tel:14416"]')).toBeVisible();
  await expect(crisis.locator('a[href="tel:112"]')).toBeVisible();
  await expect(crisis).toContainText("has not told anyone");

  await page.getByText("Your last 7 days").click();
  await page.getByRole("button", { name: /^Delete Stressed/ }).click();
  await expect(page.getByText("Long day at work")).toHaveCount(0);

  await page.getByTestId("tab-bar").getByRole("link", { name: "Profile" }).click();
  await page.getByRole("button", { name: "Stop and erase them" }).click();
  await page.getByRole("button", { name: "Yes, erase everything" }).click();
  await expect(page.getByText("Your mood check-ins are erased and switched off.")).toBeVisible();
  await page.getByTestId("tab-bar").getByRole("link", { name: "Home" }).click();
  await expect(page.getByTestId("wellness-consent").filter({ visible: true })).toBeVisible();

  await page.getByTestId("tab-bar").getByRole("link", { name: "Profile" }).click();
  await page.getByRole("button", { name: "Sign out of this device" }).click();
  await expect(page).toHaveURL(/\/login/);
});

test("the menu marks the current place and stays off the emergency page", async ({ page }) => {
  await register(page, "Rohan Verma", `rohan${run}@example.com`);
  const top = page.getByRole("navigation", { name: "Main" });
  await expect(top.getByRole("link", { name: "Home" })).toHaveAttribute("aria-current", "page");
  await top.getByRole("link", { name: "Health" }).click();
  await expect(page).toHaveURL(/\/family$/);
  await expect(top.getByRole("link", { name: "Health" })).toHaveAttribute("aria-current", "page");
  await expect(page.getByTestId("tab-bar")).toBeHidden();

  await page.setViewportSize({ width: 390, height: 844 });
  await expect(page.getByTestId("tab-bar")).toBeVisible();
  await page.getByRole("link", { name: "Emergency", exact: true }).click();
  await expect(page).toHaveURL(/\/emergency$/);
  await expect(page.getByTestId("tab-bar")).toHaveCount(0);
});

test("crisis help opens without signing in", async ({ page }) => {
  await page.goto("/support");
  await expect(page.getByRole("heading", { name: "You are not alone." })).toBeVisible();
  await expect(page.locator('a[href="tel:14416"]')).toBeVisible();
  await expect(page.locator('a[href="tel:112"]')).toBeVisible();
  await expect(page.locator('a[href="tel:18008914416"]')).toBeVisible();
});
