import { expect, test } from "@playwright/test";

const run = Date.now().toString().slice(-7);
const PASSWORD = "Correct-Horse-42";
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "admin@care.test";
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";

test("family adds parent, invites sibling, ops records consent", async ({ browser }) => {
  // 1. Son registers and adds his father.
  const sonCtx = await browser.newContext();
  const son = await sonCtx.newPage();
  await son.goto("/register");
  await son.getByLabel("Your full name", { exact: true }).fill("Amit Sharma");
  await son.getByLabel("Email", { exact: true }).fill(`amit${run}@example.com`);
  await son.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await son.getByRole("button", { name: "Create account" }).click();
  await expect(son.getByRole("heading", { name: "Your family" })).toBeVisible();

  await son.getByRole("link", { name: "Add a parent" }).click();
  await son.getByLabel("Full name", { exact: true }).fill("Ramesh Sharma");
  await son.getByLabel("What should we call them?", { exact: true }).fill("Sharma");
  await son.getByLabel("Their mobile number", { exact: true }).fill(`+9198${run}0`);
  await son.getByLabel("House / street", { exact: true }).fill("12 Gandhi Nagar");
  await son.getByLabel("City", { exact: true }).fill("Jaipur");
  await son.getByLabel("State", { exact: true }).fill("Rajasthan");
  await son.getByLabel("PIN code", { exact: true }).fill("302015");
  await son.getByLabel("Access notes (optional)", { exact: true }).fill("Spare key with Verma ji, No. 14");
  await son.getByRole("button", { name: "Save" }).click();

  await expect(son.getByRole("heading", { name: "Sharma ji" })).toBeVisible();
  await expect(son.getByText("Waiting for consent")).toBeVisible();
  await expect(son.getByText(/No calls are being made yet/)).toBeVisible();
  const seniorUrl = son.url();

  // 2. Son invites his sister without health access.
  await son.getByLabel("Their email", { exact: true }).fill(`neha${run}@example.com`);
  await son.getByRole("button", { name: "Create invitation link" }).click();
  const link = (await son.locator("p.font-mono").textContent())!.trim();
  expect(link).toContain("/invite?token=");

  // 3. Sister opens the link, registers, accepts.
  const sisCtx = await browser.newContext();
  const sis = await sisCtx.newPage();
  await sis.goto(link);
  await expect(sis.getByRole("heading", { name: "Sign in" })).toBeVisible();
  await sis.getByRole("link", { name: "Create a family account" }).click();
  await sis.getByLabel("Your full name", { exact: true }).fill("Neha Sharma");
  await sis.getByLabel("Email", { exact: true }).fill(`neha${run}@example.com`);
  await sis.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await sis.getByRole("button", { name: "Create account" }).click();
  await expect(sis.getByText(/invited you to join/)).toBeVisible();
  await sis.getByRole("button", { name: "Accept invitation" }).click();
  await expect(sis.getByRole("link", { name: /Sharma ji/ })).toBeVisible();
  await sis.getByRole("link", { name: /Sharma ji/ }).click();
  await expect(sis.getByText("Spare key with Verma ji")).toHaveCount(0); // not a manager
  await expect(sis.getByRole("heading", { name: "Health notes" })).toHaveCount(0); // no health permission

  // 4. Admin records the father's verbal consent for calls.
  const opsCtx = await browser.newContext();
  const ops = await opsCtx.newPage();
  await ops.goto("/login");
  await ops.getByLabel("Email or phone (+91…)", { exact: true }).fill(ADMIN_EMAIL);
  await ops.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(ADMIN_PASSWORD);
  await ops.getByRole("button", { name: "Sign in" }).click();
  await expect(ops.getByRole("heading", { name: "Everyone on CareCircle" })).toBeVisible();
  await ops.getByRole("link", { name: "Operations", exact: true }).click();
  await expect(ops.getByRole("heading", { name: "Care operations" })).toBeVisible();
  await ops.getByRole("link", { name: /Ramesh Sharma/ }).first().click();
  await ops.getByLabel("Evidence reference", { exact: true }).fill(`consent-call-${run}`);
  await ops.getByRole("button", { name: "Record" }).click();
  await expect(ops.getByText("Recorded Scheduled calls: Granted.")).toBeVisible();

  // 5. Son now sees calls allowed (which is explicitly not a "safe" status).
  await son.goto(seniorUrl);
  await expect(son.getByText("Check-ins allowed")).toBeVisible();
  await expect(son.getByText(/does not mean they have been checked on today/)).toBeVisible();
});

test("signed-out visitor is sent to sign in, and a stranger cannot open someone else's parent", async ({ page }) => {
  await page.goto("/family");
  await expect(page).toHaveURL(/\/login\?next=%2Ffamily/);

  await page.goto("/register");
  await page.getByLabel("Your full name", { exact: true }).fill("Stranger");
  await page.getByLabel("Email", { exact: true }).fill(`stranger${run}@example.com`);
  await page.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await page.getByRole("button", { name: "Create account" }).click();
  await expect(page.getByRole("heading", { name: "Your family" })).toBeVisible();
  await page.goto("/family/seniors/00000000-0000-0000-0000-000000000000");
  await expect(page.getByText("Senior not found")).toBeVisible();
});
