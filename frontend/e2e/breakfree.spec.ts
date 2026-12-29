import { expect, test } from "@playwright/test";

const run = Date.now().toString().slice(-7);

test("small tasks, habits, focus and screen time: agree first, tick from Home, erase from Profile", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/register");
  await page.getByLabel("Your full name", { exact: true }).fill("Priya Sharma");
  await page.getByLabel("Email", { exact: true }).fill(`breakfree${run}@example.com`);
  await page.getByLabel("Password", { exact: true }).filter({ visible: true }).fill("Correct-Horse-42");
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page).toHaveURL(/\/home$/);

  const tabs = page.getByTestId("tab-bar");
  await tabs.getByRole("link", { name: "BreakFree" }).click();
  await expect(page.getByText(/CareCircle can't see or measure your other apps/)).toBeVisible();
  await expect(page.getByLabel("Add a small task")).toHaveCount(0);
  await page.getByLabel("I am 18 or older, and I agree to this").filter({ visible: true }).check();
  await page.getByRole("button", { name: "Start", exact: true }).filter({ visible: true }).click();

  await page.getByLabel("Add a small task").fill("Call Maa");
  await page.getByRole("button", { name: "Add task" }).click();
  await expect(page.getByRole("checkbox", { name: "Call Maa" })).toBeVisible();
  await page.getByRole("button", { name: "Take a short walk" }).click();
  await page.getByRole("checkbox", { name: "Take a short walk, today" }).check();
  await expect(page.getByTestId("habit-row")).toContainText("1 of the last 7 days");

  // A goal first, then what the person says they used. Going over is not scolded.
  await page.getByLabel("Social media, minutes").fill("60");
  await page.getByRole("button", { name: "Save goal" }).click();
  await expect(page.getByRole("heading", { name: "How much today?" })).toBeVisible();
  await page.getByLabel("Social media, minutes").fill("30");
  await page.getByLabel("Of that, reels (optional)").fill("40");
  await page.getByRole("button", { name: "Save today" }).click();
  await expect(page.getByText(/Reels are part of your social media time/)).toBeVisible();
  await page.getByLabel("Social media, minutes").fill("75");
  await page.getByRole("button", { name: "Save today" }).click();
  await expect(page.getByTestId("screen-today")).toContainText("Tomorrow is a new day");
  await expect(page.getByTestId("week-now")).toContainText("1 h 15 min");

  // Ticking on Home shows in BreakFree.
  await tabs.getByRole("link", { name: "Home" }).click();
  await page.getByTestId("small-goals").getByRole("checkbox", { name: "Call Maa" }).check();
  await expect(page.getByTestId("small-goals").getByRole("checkbox", { name: "Take a short walk" })).toBeChecked();
  await page.goto("/breakfree");
  await expect(page.getByRole("checkbox", { name: "Call Maa" })).toBeChecked();

  // The focus timer survives a reload, saves once at the end, and offers a break.
  await page.clock.install();
  await page.reload();
  await page.getByRole("button", { name: "Start focusing" }).click();
  await page.clock.runFor(60_000);
  await page.reload();
  await expect(page.getByTestId("focus-clock")).toContainText(/2[34]:\d\d/);
  await page.clock.fastForward("24:30");
  await expect(page.getByText("Well done, time for a short break.")).toBeVisible();
  await expect(page.getByText("25 minutes of focus today")).toBeVisible();
  await page.getByRole("button", { name: "Start a 5-minute break" }).click();
  await page.clock.fastForward("05:01");
  await expect(page.getByText("Break over.")).toBeVisible();
  await expect(page.getByText("25 minutes of focus today")).toBeVisible();

  await page.goto("/profile");
  await page.getByRole("button", { name: "Stop and erase them" }).click();
  await page.getByRole("button", { name: "Yes, erase everything" }).click();
  await expect(page.getByText("Everything in BreakFree is erased and switched off.")).toBeVisible();
  await page.goto("/breakfree");
  await expect(page.getByTestId("breakfree-consent")).toBeVisible();
});
