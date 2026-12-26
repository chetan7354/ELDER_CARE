import { Browser, expect, Page, test } from "@playwright/test";

/*
 * One-tap emergency help, booked like a ride. Real accounts and API calls; only GPS positions are set by the browser.
 */
const run = Date.now().toString().slice(-7);
const letters = run.split("").map((d) => "abcdefghij"[Number(d)]).join("");
const PASSWORD = "Correct-Horse-42";
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "admin@care.test";
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";
// Unique to this run, so a hospital from an earlier run on a shared database (asked up to 25 km away) is not nearer.
const SPOT = { latitude: 14 + Number(run.slice(-4)) / 2500, longitude: 74 + Number(run.slice(-5, -1).split("").reverse().join("")) / 2500 };
const KM = 1 / 111.195;
const north = (km: number) => ({ latitude: SPOT.latitude + km * KM, longitude: SPOT.longitude, accuracy: 10 });

async function phone(browser: Browser, km: number) {
  const ctx = await browser.newContext({ geolocation: north(km), permissions: ["geolocation"], viewport: { width: 390, height: 844 } });
  return ctx.newPage();
}

async function signUpFamily(p: Page, name: string, mail: string) {
  await p.goto("/register");
  await p.getByLabel("Your full name", { exact: true }).fill(name);
  await p.getByLabel("Email", { exact: true }).fill(mail);
  await p.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await p.getByRole("button", { name: "Create account" }).click();
  await expect(p.getByRole("heading", { name: "Your family" })).toBeVisible();
}

async function signUpHelper(p: Page, name: string, mobile: string, mail: string, hospital?: string) {
  await p.goto("/responder/register");
  if (hospital) {
    await p.getByLabel("I am joining as").selectOption("HOSPITAL");
    await p.getByLabel("Hospital or ambulance service name").fill(hospital);
    await p.getByLabel("Contact person's full name").fill(name);
    await p.getByLabel("Emergency desk number").fill(mobile);
  } else {
    await p.getByLabel("Full name (as on your ID)").fill(name);
    await p.getByLabel("Mobile number").fill(mobile);
    await p.getByLabel("I can take someone to hospital in my vehicle").check();
  }
  await p.getByLabel("City").fill("Davangere");
  await p.getByLabel("Email").fill(mail);
  await p.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await p.getByRole("button", { name: "Sign up" }).click();
  await expect(p.getByTestId("verification")).toContainText("checking your identity");
  await p.getByRole("button", { name: "Share my current location" }).click();
  await expect(p.getByText(/Location shared/)).toBeVisible();
}

test("one tap brings the nearest helper, who is followed live to the hospital; a parent's phone needs no login", async ({ browser }) => {
  test.setTimeout(150_000);
  const helper = await phone(browser, 1.2);
  const hospital = await phone(browser, 3);
  await signUpHelper(helper, `Imran ${letters} Shaikh`, `+9193${run}1`, `helper${run}@example.com`);
  await signUpHelper(hospital, `Desk ${letters}`, `+9193${run}2`, `hospital${run}@example.com`, `City Hospital ${letters}`);

  const ops = await (await browser.newContext()).newPage();
  await ops.goto("/login");
  await ops.getByLabel("Email or phone (+91…)", { exact: true }).fill(ADMIN_EMAIL);
  await ops.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(ADMIN_PASSWORD);
  await ops.getByRole("button", { name: "Sign in" }).click();
  await expect(ops.getByRole("heading", { name: "Everyone on CareCircle" })).toBeVisible();
  await ops.goto("/ops/responders");
  for (const name of [`Imran ${letters} Shaikh`, `City Hospital ${letters}`]) {
    const row = ops.getByTestId("responder-row").filter({ hasText: name });
    await row.getByLabel(/Note \(required\)/).fill("Papers seen in person");
    await row.getByRole("button", { name: "Verify" }).click();
    await expect(row).toContainText("Verified");
  }
  for (const p of [helper, hospital]) {
    await p.reload();
    await p.getByRole("button", { name: "Go on duty" }).click();
    await expect(p.getByTestId("duty")).toHaveText("on duty");
  }

  // --- For yourself: an accidental press can be stopped, a real one goes out by itself. ---
  const me = await phone(browser, 0);
  await signUpFamily(me, `Kamla ${letters}`, `kamla${run}@example.com`);
  await me.getByRole("link", { name: "Emergency", exact: true }).click();
  await me.getByLabel("Your mobile number, so the helper can call you").fill("+919812345678");
  await me.getByTestId("sos-press").click();
  await expect(me.getByTestId("sos-countdown")).toBeVisible();
  await me.getByRole("button", { name: "Stop, I pressed by mistake" }).click();
  await expect(me.getByTestId("sos-press")).toBeVisible();
  await me.getByText("Take me to hospital").click();
  await me.getByTestId("sos-press").click();
  await expect(me.getByTestId("sos-status")).toHaveText("Finding someone near you", { timeout: 15_000 });
  await expect(me.getByTestId("sos-asked")).toContainText("Asked 1 person and 1 hospital nearby");
  await expect(me.getByRole("link", { name: "Call 112" })).toBeVisible();

  // The helper's page rings by itself. No name or place before accepting.
  const offer = helper.getByTestId("sos-offer");
  await expect(offer).toContainText("Emergency 1.2 km from you", { timeout: 15_000 });
  await expect(offer).not.toContainText("Kamla");
  await expect(hospital.getByTestId("sos-offer")).toBeVisible({ timeout: 15_000 });
  await offer.getByRole("button", { name: "Accept, I'm going now" }).click();
  const job = helper.getByTestId("sos-job");
  await expect(job).toContainText(`Go to Kamla ${letters}`);
  await expect(job.getByRole("link", { name: "Directions" })).toHaveAttribute("href", /destination=1\d\.\d+,7\d/);
  await expect(hospital.getByTestId("sos-offer")).toHaveCount(0, { timeout: 15_000 });

  await expect(me.getByTestId("sos-status")).toHaveText("Imran S. is coming to you", { timeout: 15_000 });
  await expect(me.getByTestId("pin-helper")).toBeVisible();
  expect(await me.getByTestId("safety-code").textContent()).toBe(await helper.getByTestId("job-code").textContent());

  // The helper moves; the person sees the distance shrink without doing anything.
  await helper.context().setGeolocation(north(0.4));
  await expect(me.getByTestId("sos-eta")).toContainText("400 m away", { timeout: 30_000 });

  await job.getByRole("button", { name: "I've reached them" }).click();
  await expect(me.getByTestId("sos-status")).toHaveText("Imran S. is with you", { timeout: 15_000 });
  await job.getByLabel(/Taking them to hospital/).fill("Bapuji Hospital");
  await job.getByRole("button", { name: "We are leaving for hospital" }).click();
  await expect(me.getByTestId("sos-status")).toHaveText("Going to Bapuji Hospital", { timeout: 15_000 });
  await job.getByLabel("How did it end?").selectOption("REACHED_HOSPITAL");
  await job.getByRole("button", { name: "Finish" }).click();
  await expect(helper.getByTestId("sos-job")).toHaveCount(0);
  await expect(me.getByTestId("sos-status")).toHaveText("Help request finished", { timeout: 15_000 });

  // --- A parent's phone: a private link, one button, no login. The family is alerted and follows it. ---
  await me.goto("/family/seniors/new");
  await me.getByLabel("Full name", { exact: true }).fill(`Shanti ${letters}`);
  await me.getByLabel("What should we call them?", { exact: true }).fill("Shanti");
  await me.getByLabel("Their mobile number", { exact: true }).fill(`+9193${run}3`);
  await me.getByLabel("House / street", { exact: true }).fill("22 PJ Extension");
  await me.getByLabel("City", { exact: true }).fill("Davangere");
  await me.getByLabel("State", { exact: true }).fill("Karnataka");
  await me.getByLabel("PIN code", { exact: true }).fill("577002");
  await me.getByRole("button", { name: "Save" }).click();
  await expect(me.getByRole("heading", { name: "Shanti ji" })).toBeVisible();
  await me.getByRole("button", { name: "Set location" }).click();
  await me.getByLabel("Latitude, longitude").fill(`${SPOT.latitude.toFixed(6)}, ${SPOT.longitude.toFixed(6)}`);
  await me.getByRole("button", { name: "Save", exact: true }).click();
  await expect(me.getByText("Home location saved.")).toBeVisible();
  await me.getByRole("button", { name: "Create the button link" }).click();
  const link = await me.getByLabel("Private link (shown only now)").inputValue();

  // This phone refuses location: help still goes out, to the saved home.
  const parent = await (await browser.newContext({ viewport: { width: 390, height: 844 } })).newPage();
  await parent.goto(link);
  await expect(parent.getByRole("heading", { name: "Shanti ji" })).toBeVisible();
  await parent.getByTestId("sos-press").click();
  await parent.getByRole("button", { name: "Send now" }).click();
  await expect(parent.getByTestId("sos-status")).toHaveText("Finding someone near you", { timeout: 20_000 });

  await hospital.getByTestId("sos-offer").getByRole("button", { name: "Accept, I'm going now" }).click({ timeout: 15_000 });
  await expect(hospital.getByTestId("sos-address")).toContainText("22 PJ Extension");
  await expect(parent.getByTestId("sos-status")).toHaveText(`City Hospital ${letters} is coming to you`, { timeout: 15_000 });
  await me.goto("/family");
  await expect(me.getByTestId("active-sos")).toContainText(`Emergency: Shanti jiCity Hospital ${letters} accepted.`);
  await expect(me.getByText("EMERGENCY: Shanti ji needs help now")).toBeVisible();
  await me.getByTestId("active-sos").click();
  await expect(me.getByTestId("sos-status")).toContainText("is coming to Shanti ji");
  await ops.goto("/ops");
  await expect(ops.getByTestId("ops-sos").filter({ hasText: "Shanti ji" }).first()).toContainText(`City Hospital ${letters}`);

  await parent.getByRole("button", { name: "Cancel request" }).click();
  await parent.getByRole("button", { name: "Yes, cancel" }).click();
  await expect(parent.getByTestId("sos-status")).toHaveText("Request cancelled");
  await expect(hospital.getByTestId("sos-job")).toHaveCount(0, { timeout: 15_000 });

  // Switched off by the family: the old link stops working and says what to do.
  await me.goto("/family");
  await me.getByRole("link", { name: "Shanti ji", exact: true }).click();
  await me.getByRole("button", { name: "Switch off" }).click();
  await expect(me.getByTestId("sos-button-status")).toContainText("Not set up yet");
  await parent.reload();
  await expect(parent.getByText(/This emergency button is switched off/)).toBeVisible();
});
