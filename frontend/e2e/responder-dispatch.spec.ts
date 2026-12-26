import { expect, test } from "@playwright/test";

/*
 * Stage 4 of escalation: the nearest verified, on-duty responder is asked to visit.
 * Real accounts and real API calls; only the phones' GPS positions are set by the test browser.
 */
const run = Date.now().toString().slice(-7);
const letters = run.split("").map((d) => "abcdefghij"[Number(d)]).join("");
const PASSWORD = "Correct-Horse-42";
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL ?? "admin@care.test";
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD ?? "";
// A home position unique to this run, so responders from earlier runs on a shared database are never nearer.
const HOME = { latitude: 20 + Number(run.slice(-4)) / 1000, longitude: 78.5 };
const KM = 1 / 111.195;

test("family asks for a check, the nearest verified responder accepts, visits, and the family sees the result", async ({ browser }) => {
  const parent = `Shanti Devi ${letters}`;

  // Family: account, parent, and the home's map point.
  const son = await (await browser.newContext()).newPage();
  await son.goto("/register");
  await son.getByLabel("Your full name", { exact: true }).fill("Rohit Verma");
  await son.getByLabel("Email", { exact: true }).fill(`rohit${run}@example.com`);
  await son.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await son.getByRole("button", { name: "Create account" }).click();
  await son.getByRole("link", { name: "Add a parent" }).click();
  await son.getByLabel("Full name", { exact: true }).fill(parent);
  await son.getByLabel("What should we call them?", { exact: true }).fill("Shanti");
  await son.getByLabel("Their mobile number", { exact: true }).fill(`+9196${run}7`);
  await son.getByLabel("House / street", { exact: true }).fill("22 Rajpur Road");
  await son.getByLabel("City", { exact: true }).fill("Nagpur");
  await son.getByLabel("State", { exact: true }).fill("Maharashtra");
  await son.getByLabel("PIN code", { exact: true }).fill("440001");
  await son.getByRole("button", { name: "Save" }).click();
  await expect(son.getByRole("heading", { name: "Shanti ji" })).toBeVisible();
  const seniorUrl = son.url();
  await expect(son.getByTestId("home-location")).toContainText("Not set");
  await son.getByRole("button", { name: "Set location" }).click();
  await son.getByLabel("Latitude, longitude").fill(`${HOME.latitude.toFixed(6)}, ${HOME.longitude.toFixed(6)}`);
  await son.getByRole("button", { name: "Save", exact: true }).click();
  await expect(son.getByText("Home location saved.")).toBeVisible();

  // Care team: the parent's consent to calls and to home visits.
  const ops = await (await browser.newContext()).newPage();
  await ops.goto("/login");
  await ops.getByLabel("Email or phone (+91…)", { exact: true }).fill(ADMIN_EMAIL);
  await ops.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(ADMIN_PASSWORD);
  await ops.getByRole("button", { name: "Sign in" }).click();
  await expect(ops.getByRole("heading", { name: "Everyone on CareCircle" })).toBeVisible();
  await ops.getByRole("link", { name: "Operations", exact: true }).click();
  await expect(ops.getByRole("heading", { name: "Care operations" })).toBeVisible();
  await ops.getByRole("link", { name: new RegExp(parent) }).first().click();
  for (const purpose of ["SCHEDULED_CALLS", "RESPONDER_VISITS"]) {
    await ops.getByLabel("Purpose", { exact: true }).selectOption(purpose);
    await ops.getByLabel("Evidence reference", { exact: true }).fill(`consent-${purpose}-${run}`);
    await ops.getByRole("button", { name: "Record" }).click();
    await expect(ops.getByText(/^Recorded .*: Granted\.$/)).toBeVisible();
  }

  // Responder: signs up and shares a position 0.8 km from the home.
  const responderCtx = await browser.newContext({
    geolocation: { latitude: HOME.latitude + 0.8 * KM, longitude: HOME.longitude }, permissions: ["geolocation"],
  });
  const resp = await responderCtx.newPage();
  await resp.goto("/responder/register");
  await resp.getByLabel("Full name (as on your ID)").fill(`Imran ${letters} Shaikh`);
  await resp.getByLabel("Mobile number").fill(`+9195${run}8`);
  await resp.getByLabel("City").fill("Nagpur");
  await resp.getByLabel("Email").fill(`imran${run}@example.com`);
  await resp.getByLabel("Password", { exact: true }).filter({ visible: true }).fill(PASSWORD);
  await resp.getByRole("button", { name: "Sign up" }).click();
  await expect(resp.getByTestId("verification")).toContainText("checking your identity");
  await expect(resp.getByRole("button", { name: "Go on duty" })).toBeDisabled();
  await resp.getByRole("button", { name: "Share my current location" }).click();
  await expect(resp.getByText(/Location shared/)).toBeVisible();

  // Care team verifies them.
  await ops.goto("/ops/responders");
  const row = ops.getByTestId("responder-row").filter({ hasText: `Imran ${letters} Shaikh` });
  await row.getByLabel(/Note \(required\)/).fill("Aadhaar seen in person; police verification ref PV-123");
  await row.getByRole("button", { name: "Verify" }).click();
  await expect(row).toContainText("Verified");

  // Responder goes on duty.
  await resp.reload();
  await resp.getByRole("button", { name: "Go on duty" }).click();
  await expect(resp.getByTestId("duty")).toHaveText("on duty");

  // Family asks for someone to check.
  await son.goto(seniorUrl);
  await son.getByRole("button", { name: "Ask someone to check on them" }).click();
  await son.getByLabel("What's worrying you?").fill("Not picking up since morning");
  await son.getByRole("button", { name: "Send request" }).click();
  await son.getByTestId("incident-row").first().click();
  const panel = son.getByTestId("dispatch-panel");
  await expect(panel).toContainText("Asking the nearest verified responder");
  await expect(panel.getByTestId("dispatch-offer")).toContainText("Imran S.");
  await expect(panel.getByTestId("dispatch-offer")).toContainText("Waiting for answer");
  await expect(panel.getByTestId("dispatch-offer")).toContainText(/0\.8 km|800 m|790 m|810 m/);

  // Responder: the offer shows the area, not the address. Accept → address appears.
  await resp.reload();
  const offer = resp.getByTestId("offer-card");
  await expect(offer).toContainText("Their family asked for someone to check on them");
  await expect(offer).toContainText("The address is shown after you accept");
  await offer.getByRole("button", { name: "Accept, I'm going" }).click();
  const visit = resp.getByTestId("live-visit");
  await expect(visit.getByTestId("visit-address")).toContainText("22 Rajpur Road");
  await expect(visit).toContainText("not medical help");

  await son.reload();
  await expect(son.getByTestId("dispatch-status")).toHaveText("A responder accepted and is on the way");

  await visit.getByRole("button", { name: "I've reached the address" }).click();
  await resp.getByLabel("What did you find?").selectOption("SAFE_AND_WELL");
  await resp.getByRole("button", { name: "Send to family and care team" }).click();
  await expect(resp.getByTestId("live-visit")).toHaveCount(0);

  await son.reload();
  await expect(son.getByTestId("dispatch-status")).toHaveText("Visit completed");
  await expect(son.getByTestId("incident-status")).toHaveText("Closed");
  await expect(son.getByText(/Safe confirmed by responder/).first()).toBeVisible();
});
