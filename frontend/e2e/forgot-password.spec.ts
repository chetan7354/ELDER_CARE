import { expect, test } from "@playwright/test";

/* The browser suite runs without an email provider, so it checks the honest "not set up" path.
   Sending and using a real link is covered by PasswordResetIntegrationTest in the backend. */
test("forgot password: reachable from sign in, honest when email isn't set up, and a link is required", async ({ page }) => {
  await page.goto("/login");
  await page.getByRole("link", { name: "Forgot password?" }).click();
  await expect(page.getByRole("heading", { name: "Forgot your password?" })).toBeVisible();
  await expect(page.getByTestId("email-not-set-up")).toBeVisible();
  await page.getByLabel("Email", { exact: true }).fill(`someone${Date.now()}@example.com`);
  await page.getByRole("button", { name: "Send reset link" }).click();
  await expect(page.getByText("If an account uses this email, a reset link is on its way.")).toBeVisible();

  await page.goto("/reset-password");
  await page.getByLabel("New password", { exact: true }).fill("Brand-New-Pass-9081");
  await page.getByLabel("Type it again", { exact: true }).fill("Brand-New-Pass-9081");
  await page.getByRole("button", { name: "Save new password" }).click();
  await expect(page.getByText("This page needs the link from the reset email.")).toBeVisible();

  await page.goto("/reset-password#token=not-a-real-token-0000000000");
  await page.getByLabel("New password", { exact: true }).fill("Brand-New-Pass-9081");
  await page.getByLabel("Type it again", { exact: true }).fill("Brand-New-Pass-9081");
  await page.getByRole("button", { name: "Save new password" }).click();
  await expect(page.getByText("This reset link has expired or was already used.")).toBeVisible();
});
