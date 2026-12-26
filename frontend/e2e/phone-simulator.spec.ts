import { Browser, expect, Page, test } from "@playwright/test";

/*
 * Free test mode: the phone line is simulated, everything after it is the real system.
 * The ops user plays the parent in /ops/simulator.
 */
const run = Date.now().toString().slice(-7);
const letters = run.split("").map((d) => "abcdefghij"[Number(d)]).join("");
const PASSWORD = "Correct-Horse-42";
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "admin@care.test";
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";

async function familyWithConsentedParent(browser: Browser, tag: string, fullName: string) {
  const son = await (await browser.newContext()).newPage();
  await son.goto("/register");
  await son.getByLabel("Your full name", { exact: true }).fill("Vikas Gupta");
  await son.getByLabel("Email", { exact: true }).fill(`vikas${tag}${run}@example.com`);
  await son.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await son.getByRole("button", { name: "Create account" }).click();
  await expect(son.getByRole("heading", { name: "Your family" })).toBeVisible();
  await son.getByRole("link", { name: "Add a parent" }).click();
  await son.getByLabel("Full name", { exact: true }).fill(fullName);
  await son.getByLabel("What should we call them?", { exact: true }).fill("Kamla");
  await son.getByLabel("Their mobile number", { exact: true }).fill(`+9197${run}${{ a: "1", b: "2", c: "3", d: "4", e: "5" }[tag]}`);
  await son.getByLabel("House / street", { exact: true }).fill("4 Civil Lines");
  await son.getByLabel("City", { exact: true }).fill("Lucknow");
  await son.getByLabel("State", { exact: true }).fill("Uttar Pradesh");
  await son.getByLabel("PIN code", { exact: true }).fill("226001");
  await son.getByRole("button", { name: "Save" }).click();
  await expect(son.getByRole("heading", { name: "Kamla ji" })).toBeVisible();
  const seniorUrl = son.url();

  const ops = await (await browser.newContext()).newPage();
  await ops.goto("/login");
  await ops.getByLabel("Email or phone (+91…)", { exact: true }).fill(ADMIN_EMAIL);
  await ops.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(ADMIN_PASSWORD);
  await ops.getByRole("button", { name: "Sign in" }).click();
  await expect(ops.getByRole("heading", { name: "Everyone on CareCircle" })).toBeVisible();
  await ops.getByRole("link", { name: "Operations", exact: true }).click();
  await expect(ops.getByRole("heading", { name: "Care operations" })).toBeVisible();
  await ops.getByRole("link", { name: new RegExp(fullName) }).first().click();
  await ops.getByLabel("Evidence reference", { exact: true }).fill(`consent-${tag}-${run}`);
  await ops.getByRole("button", { name: "Record" }).click();
  await expect(ops.getByText("Recorded Scheduled calls: Granted.")).toBeVisible();
  return { son, ops, seniorUrl };
}

async function ring(ops: Page, fullName: string, slot: string) {
  await ops.goto("/ops/simulator");
  await expect(ops.getByText("SIMULATION · test mode")).toBeVisible();
  await ops.getByLabel("Senior", { exact: true }).selectOption({ label: `${fullName} (Lucknow)` });
  await ops.getByLabel("Which check-in", { exact: true }).selectOption(slot);
  await ops.getByLabel("Speak AI replies aloud").uncheck();
  await ops.getByRole("button", { name: "Ring the phone" }).click();
  return ops.getByTestId("sim-call").filter({ hasText: fullName });
}

async function say(call: ReturnType<Page["getByTestId"]>, text: string, expectReply: RegExp) {
  await call.getByLabel("What the parent says").fill(text);
  await call.getByRole("button", { name: "Send" }).click();
  await expect(call.getByText(expectReply)).toBeVisible();
}

test("missed call is retried, then the parent answers and the check-in completes", async ({ browser }) => {
  const name = `Kamla Devi ${letters}a`;
  const { son, ops, seniorUrl } = await familyWithConsentedParent(browser, "a", name);

  let call = await ring(ops, name, "MORNING");
  await expect(call).toContainText("attempt 1");
  await call.getByRole("button", { name: "Don't answer" }).click();
  await expect(call).toHaveCount(0);
  await expect(ops.getByText("No answer yet, will try again")).toBeVisible();

  await ops.getByRole("button", { name: "Skip the wait: retry now" }).click();
  call = ops.getByTestId("sim-call").filter({ hasText: name });
  await expect(call).toContainText("attempt 2");
  await call.getByRole("button", { name: "Answer the call" }).click();
  await expect(call.getByText(/Namaste Kamla ji, good morning/)).toBeVisible();

  await say(call, "theek hoon beta", /neend theek aayi/);
  await say(call, "haan accha soya", /dawai le li/);
  await say(call, "haan le li", /zaroorat hai/);
  await say(call, "nahi, sab theek hai", /Accha laga aapse baat karke/);
  await expect(call.getByText("Call ended.")).toBeVisible();
  await expect(ops.getByText("Check-in completed").first()).toBeVisible();

  // The family sees the real result, including the medicine answer, never a generic "safe".
  await son.goto(seniorUrl);
  await expect(son.getByText("Check-in completed").first()).toBeVisible();
  await expect(son.getByText(/Medicine:/).first()).toBeVisible();
  await expect(son.getByText(/\bSafe\b/)).toHaveCount(0);
});

test("parent reports a fall: flagged as a possible emergency and raised for the care team", async ({ browser }) => {
  const name = `Kamla Devi ${letters}b`;
  const { son, ops, seniorUrl } = await familyWithConsentedParent(browser, "b", name);

  const call = await ring(ops, name, "EVENING");
  await call.getByRole("button", { name: "Answer the call" }).click();
  await expect(call.getByText(/shubh sandhya/)).toBeVisible();
  await call.getByLabel("What the parent says").fill("main bathroom mein gir gaya, uth nahi pa raha");
  await call.getByRole("button", { name: "Send" }).click();
  await expect(call.getByText(/Flagged as a possible emergency/)).toBeVisible();

  await ops.goto("/ops");
  await expect(ops.getByRole("heading", { name: /Needs attention/ })).toBeVisible();
  await expect(ops.getByText(name).first()).toBeVisible();

  await son.goto(seniorUrl);
  await expect(son.getByText("Possible emergency, care team alerted").first()).toBeVisible();
});

test("AI asks about each medicine by name; a missed dose is shown, and the son can record what he verified", async ({ browser }) => {
  const name = `Kamla Devi ${letters}c`;
  const { son, ops, seniorUrl } = await familyWithConsentedParent(browser, "c", name);

  await son.goto(seniorUrl);
  await son.getByRole("button", { name: "Add a medicine" }).click();
  await son.getByLabel("Medicine name (as on the prescription)").fill("Amlodipine 5mg");
  await son.getByLabel("How should we say it on the call?").fill("BP ki goli");
  await son.getByLabel("Dose (copy from the prescription)").fill("1 tablet after breakfast");
  await son.getByRole("button", { name: "Save medicine" }).click();
  await expect(son.getByTestId("medication").filter({ hasText: "Amlodipine 5mg" })).toContainText("Dose as entered: 1 tablet after breakfast");

  const call = await ring(ops, name, "MORNING");
  await call.getByRole("button", { name: "Answer the call" }).click();
  await expect(call.getByText(/good morning/)).toBeVisible();
  await say(call, "theek hoon", /neend theek aayi/);
  await say(call, "haan", /apni BP ki goli le li/);
  await say(call, "nahi, bhool gayi", /zaroorat hai/);
  await say(call, "nahi", /Accha laga/);
  await expect(ops.getByText("Completed, needs follow-up").first()).toBeVisible();

  await son.goto(seniorUrl);
  const answers = son.getByRole("list", { name: "Medicine answers" });
  await expect(answers).toContainText("Amlodipine 5mg");
  await expect(answers).toContainText("said on the check-in call");
  await expect(answers).toContainText("Not taken");

  await son.getByText("Record something you checked yourself").click();
  await son.getByLabel("What you found out").selectOption("TAKEN_CONFIRMED");
  await son.getByLabel("Note (optional)").fill("Phoned Maa, she took it at 11");
  await son.getByRole("button", { name: "Save", exact: true }).click();
  await expect(answers).toContainText("recorded by Vikas Gupta");
  await expect(answers).toContainText("Taken (confirmed)");
});

test("parent can't be reached: son is alerted, dashboard says 'unable to verify', son confirms, dashboard says confirmed by a person", async ({ browser }) => {
  const name = `Kamla Devi ${letters}d`;
  const { son, ops } = await familyWithConsentedParent(browser, "d", name);

  await son.goto("/family");
  const card = son.getByTestId("parent-card").filter({ hasText: "Kamla ji" });
  await expect(card.getByTestId("safety-status")).toContainText("Not yet contacted today");

  const call = await ring(ops, name, "MORNING");
  await call.getByRole("button", { name: "Invalid number" }).click();
  await expect(call).toHaveCount(0);

  // Care team sees it, waiting for family first.
  await ops.goto("/ops");
  await expect(ops.getByTestId("incident-row").filter({ hasText: name })).toContainText("Waiting for family");

  await son.goto("/family");
  await expect(card.getByTestId("safety-status")).toContainText("Unable to verify");
  await son.getByRole("link", { name: /Important: we couldn't reach Kamla ji/ }).click();
  await expect(son.getByRole("heading", { name: "Repeated unanswered" })).toBeVisible();
  await expect(son.getByText(/our care team takes over/)).toBeVisible();
  // The email job runs in the background; the page refreshes every 10 s, so allow for one refresh.
  await expect(son.getByText(/Email: Not set up/)).toBeVisible({ timeout: 15_000 });
  await son.getByLabel("Note (optional)").fill("Spoke to Maa, phone was on silent");
  await son.getByRole("button", { name: "I spoke to them, they're okay" }).click();
  await expect(son.getByTestId("incident-status")).toHaveText("Closed");

  await son.goto("/family");
  await expect(card.getByTestId("safety-status")).toContainText("Confirmed okay by a person");
});

test("possible emergency: care team console shows it as critical, staff close it with an outcome", async ({ browser }) => {
  const name = `Kamla Devi ${letters}e`;
  const { son, ops } = await familyWithConsentedParent(browser, "e", name);
  const call = await ring(ops, name, "EVENING");
  await call.getByRole("button", { name: "Answer the call" }).click();
  await say(call, "bachao, seene mein dard hai", /112/);

  await son.goto("/family");
  await expect(son.getByTestId("parent-card").filter({ hasText: "Kamla ji" }).getByTestId("safety-status"))
    .toContainText("Possible emergency in progress");

  await ops.goto("/ops");
  const row = ops.getByTestId("incident-row").filter({ hasText: name });
  await expect(row).toContainText("Critical");
  await expect(row).toContainText("Care team handling");
  await row.click();
  await expect(ops.getByText(/call 112 now/)).toBeVisible();
  await ops.getByRole("button", { name: "I'll handle this" }).click();
  await expect(ops.getByText("Assigned to you.")).toBeVisible();
  await ops.getByLabel("Add a note to the timeline").fill("Called her, son is going over");
  await ops.getByRole("button", { name: "Add note" }).click();
  await expect(ops.getByText("Note added.")).toBeVisible();
  await ops.getByLabel("Outcome").selectOption("HELP_ARRANGED");
  await expect(ops.getByRole("button", { name: "Close with this outcome" })).toBeDisabled();
  await ops.getByLabel("What was confirmed, and how?").fill("Spoke to her and her son; son took her to the clinic");
  await ops.getByRole("button", { name: "Close with this outcome" }).click();
  await expect(ops.getByTestId("incident-status")).toHaveText("Closed");
  await expect(ops.getByRole("list", { name: "Incident timeline" })).toContainText("Called her, son is going over");
});
