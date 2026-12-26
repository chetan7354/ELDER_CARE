import { expect, Page, test } from "@playwright/test";

/* The owner's panel on a real stack: counts, verifying a helper, blocking, and deleting an account for good. */
const run = Date.now().toString().slice(-7);
const letters = run.split("").map((d) => "abcdefghij"[Number(d)]).join("");
const PASSWORD = "Correct-Horse-42";
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "admin@care.test";
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";

async function signIn(p: Page, email: string, password: string) {
  await p.goto("/login");
  await p.getByLabel("Email or phone (+91…)", { exact: true }).fill(email);
  await p.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(password);
  await p.getByRole("button", { name: "Sign in" }).click();
}

test("the owner sees everyone, verifies a helper, blocks and deletes accounts", async ({ browser }) => {
  test.setTimeout(120_000);
  const parent = `Gopal ${letters}`;
  const son = await (await browser.newContext()).newPage();
  await son.goto("/register");
  await son.getByLabel("Your full name", { exact: true }).fill(`Rohit ${letters}`);
  await son.getByLabel("Email", { exact: true }).fill(`owner-son${run}@example.com`);
  await son.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await son.getByRole("button", { name: "Create account" }).click();
  await son.getByRole("link", { name: "Add a parent" }).click();
  await son.getByLabel("Full name", { exact: true }).fill(parent);
  await son.getByLabel("What should we call them?", { exact: true }).fill("Gopal");
  await son.getByLabel("Their mobile number", { exact: true }).fill(`+9192${run}7`);
  await son.getByLabel("House / street", { exact: true }).fill("5 Lake Road");
  await son.getByLabel("City", { exact: true }).fill("Bhopal");
  await son.getByLabel("State", { exact: true }).fill("Madhya Pradesh");
  await son.getByLabel("PIN code", { exact: true }).fill("462001");
  await son.getByRole("button", { name: "Save" }).click();
  await expect(son.getByRole("heading", { name: "Gopal ji" })).toBeVisible();

  const helper = await (await browser.newContext()).newPage();
  await helper.goto("/responder/register");
  await helper.getByLabel("Full name (as on your ID)").fill(`Imran ${letters}`);
  await helper.getByLabel("Mobile number").fill(`+9192${run}8`);
  await helper.getByLabel("City").fill("Bhopal");
  await helper.getByLabel("Email").fill(`owner-helper${run}@example.com`);
  await helper.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await helper.getByRole("button", { name: "Sign up" }).click();
  await expect(helper.getByTestId("verification")).toContainText("checking your identity");

  // Family accounts can't open the panel.
  await son.goto("/owner");
  await expect(son.getByText("This area isn't available for your account.")).toBeVisible();

  const owner = await (await browser.newContext()).newPage();
  await signIn(owner, ADMIN_EMAIL, ADMIN_PASSWORD);
  await expect(owner.getByRole("heading", { name: "Everyone on CareCircle" })).toBeVisible();
  const families = Number(await owner.getByTestId("count-families").textContent());
  expect(families).toBeGreaterThan(0);

  // Verify the helper.
  await owner.getByRole("button", { name: /^Helpers/ }).click();
  await owner.getByLabel("Search").fill(`Imran ${letters}`);
  const row = owner.getByTestId("account-row");
  await expect(row).toHaveCount(1);
  await expect(row).toContainText("Waiting for you to verify");
  await row.getByRole("button", { name: "Verify" }).click();
  await owner.getByLabel("What did you check?").fill("Aadhaar seen in person");
  await owner.getByRole("button", { name: "Save decision" }).click();
  await expect(row.getByText("Verified", { exact: true })).toBeVisible();
  await helper.reload();
  await expect(helper.getByRole("button", { name: "Go on duty" })).toBeVisible();

  // Block and unblock the family account, found by the parent's name.
  await owner.getByRole("button", { name: /^Families/ }).click();
  await owner.getByLabel("Search").fill(parent);
  await expect(row).toHaveCount(1);
  await expect(row).toContainText(`Rohit ${letters}`);
  await row.getByRole("button", { name: "Block" }).click();
  await owner.getByLabel("Reason").fill("Test");
  await owner.getByRole("button", { name: "Block account" }).click();
  await expect(row.getByText("Blocked", { exact: true })).toBeVisible();
  await son.goto("/family");
  await expect(son).toHaveURL(/\/login/);
  await row.getByRole("button", { name: "Unblock" }).click();
  await owner.getByLabel("Reason").fill("Test over");
  await owner.getByRole("button", { name: "Unblock account" }).click();
  await expect(row.getByText("Blocked", { exact: true })).toHaveCount(0);

  // Delete: the owner is told the parent goes too, and must type DELETE.
  await row.getByRole("button", { name: "Delete" }).click();
  await expect(owner.getByTestId("parents-erased")).toContainText(parent);
  const confirm = owner.getByRole("button", { name: "Delete for good" });
  await owner.getByLabel("Reason").fill("They asked us to");
  await expect(confirm).toBeDisabled();
  await owner.getByLabel("Type DELETE to confirm").fill("DELETE");
  await confirm.click();
  await expect(owner.getByText(`Rohit ${letters} was deleted.`)).toBeVisible();
  await expect(owner.getByText("Nobody matches this.")).toBeVisible();
  await expect(owner.getByTestId("count-families")).toHaveText(String(families - 1));

  await signIn(son, `owner-son${run}@example.com`, PASSWORD);
  await expect(son.getByRole("alert").filter({ hasText: "Invalid credentials" })).toBeVisible();
});
