# Testing

## How to run
Backend integration tests run against a **real PostgreSQL 16** (no in-memory DB, so constraints,
partial unique indexes and Flyway migrations are exercised exactly as in production).

```bash
createdb eldercare_test && psql -c "create role eldercare login password 'eldercare'" \
  && psql -c "alter database eldercare_test owner to eldercare"
cd backend && mvn verify
```
Override the DB with `TEST_DATABASE_URL`, `TEST_DATABASE_USERNAME`, `TEST_DATABASE_PASSWORD`.
CI (`.github/workflows/ci.yml`) runs three jobs: backend (`mvn verify` with a Postgres service), frontend (lint + build), and e2e (boots API + web, runs Playwright).

Each test truncates all tables first, so tests are independent and order-free.

## Latest results
| Date | Suite | Result |
| --- | --- | --- |
| 2026-12-20 | backend `mvn verify` (local, Postgres 16.x) | **69 passed, 0 failed** (Auth 12, SeniorAccess 11, Consent 5, CallFlow 15, JobQueue 4, Medication 7, Incident 9, FamilyDashboard 6) |
| 2026-12-23 | backend `mvn test` (local, Postgres 16.x) | **75 passed, 0 failed** (adds OnlineDeployment 2: per-visitor rate limit with proxy key, wrong key can't spoof IP; DeploymentConfig 4: pasted Postgres URL, public guard refuses example secrets) |
| 2026-12-23 | browser e2e, API with `APP_PUBLIC_DEPLOYMENT=true` + proxy key, 512 MB JVM settings | **7 passed** |
| 2026-12-24 | backend `mvn test` (local, Postgres 16.x) | **98 passed, 0 failed** (adds Geo 6: haversine, geohash, cover completeness on random points, heap = full sort; Dispatch 12: nearest-first filters, timeout → next, decline → next, accept/arrive/safe closes, two accepts at once → one wins, wrong address, nobody at the door → critical, nobody nearby, rounds exhausted, no consent / no location, family confirms → offers cancelled, access rules; Auth concurrent sign-ins) |
| 2026-12-24 | browser e2e (Chrome) | **8 passed** (adds the responder flow) |
| 2026-12-28 | backend `mvn test` and browser e2e | **177 passed, 0 failed** (adds Wellness 7); **14 browser tests passed** (adds Home, mood and crisis help 3) |
| 2026-12-29 | backend `mvn test` and browser e2e | **185 passed, 0 failed** (adds BreakFree 8); **15 browser tests passed** (adds BreakFree 1) |
| 2026-12-25 | backend `mvn test` | **107 passed, 0 failed** (adds PasswordReset 8: reset by emailed link ends old sessions, unknown email gets the same answer and no email, single use, 30-min expiry, newer link retires older, weak password keeps link usable, reset clears lockout, no provider → nothing sent, per-email rate limit) |
| 2026-12-25 | browser e2e (Chrome) | **9 passed** (adds forgot password: link on sign in, honest "email not set up" note, link required, invalid link refused) |
| 2026-12-25 | backend `mvn test`, browser e2e | **125 backend tests, 10 browser tests** (adds Sos 14 and the emergency-booking browser flow) |
| 2026-12-26 | backend `mvn test`, browser e2e | **132 backend tests, 11 browser tests** (adds OwnerPanel 7 and the owner-panel browser flow) |
| 2026-12-24 | Start-up time, one CPU core, same jar and DB | fat jar 12.9–14.2 s → unpacked + class-data sharing + quick compiler **4.3 s** |
| 2026-12-20 | Manual smoke: packaged jar booted against fresh DB; `/actuator/health` UP; register 201; unauthenticated `/seniors` 401; boot without JWT secret refused | Pass |
| 2026-12-20 | Web: `npm run lint`, `npm run build` | Pass |
| 2026-12-20 | Browser end-to-end (Playwright, Chrome) against live API + web | **7 passed** |
| — | Docker image build | **Not run** (no Docker daemon in the build environment). CI does not build the image yet. |

## What is covered (Phase 2)
| Area | Tests |
| --- | --- |
| Registration | success + audit; duplicate email (case-insensitive); weak password; unknown JSON field (`role`) rejected; self-registration can't become staff |
| Mood check-in | consent and 18+ required; order and day window; hidden from others and staff; worrying note returns help and alerts nobody; withdrawal and account deletion erase; bad input |
| BreakFree | consent and 18+ required; ticks and screen time for the last 7 days only; unfinished tasks wait a week; a focus session counts once; weeks and averages; hidden from others and staff; withdrawal and account deletion erase; limits and bad input |
| Login | generic error for wrong password and unknown account; lockout after 5 failures (correct password refused while locked); per-identifier rate limit |
| Sessions | refresh rotation; requests that renew together all succeed; replay of a rotated token after 20 seconds revokes the whole chain; the grace window does not revive a signed-out session; logout revokes; forged/missing token 401; suspended user cut off immediately despite a valid access token |
| Tenant isolation (IDOR) | unrelated family user gets 404 on view, update, family list, health, consents, invitations; list excludes; unknown id looks identical |
| Seniors | PENDING_CONSENT on creation, creator is primary; duplicate senior phone; field-level validation errors; optimistic locking (`STALE_UPDATE`) |
| Family | invitation grants exactly the chosen permissions; limited member can't edit profile/health/invite and can't see access notes; token single-use; link holder with different email is refused (and audited); revoked invitation refused; primary can't be removed; member can leave |
| Health data | permission-gated; staff need `HEALTH_DATA`; staff reads audited; health text never written to audit log |
| Contacts | trusted local contact requires recorded agreement |
| Consent | family can't record consent; SCHEDULED_CALLS GRANTED → ACTIVE, WITHDRAWN → PAUSED, with history and audit; other purposes don't activate calls; guardian must be named; evidence required; audit log admin-only |

## What is covered (Phase 3a)
| Test | Scenario |
| --- | --- |
| consentCreatesDefaultScheduleAndUpcomingCheckins | schedule + planned check-ins appear only after consent |
| seniorAnswersNormally | #1 |
| noAnswerBusySwitchedOffNetworkFailureThenUnreachable | #2–#5; retry waits honoured; state is "No answer yet" (not "Calling now") between attempts |
| invalidNumberIsNotRetried | invalid number goes straight to the care team |
| duplicateWebhookIsIgnored | #12 |
| missingWebhookIsTreatedAsFailureNeverSuccess | provider never reports → failure |
| telecomOutageRetriesAndNeverReportsSuccess | #17 |
| withdrawnConsentStopsCalls, consentWithdrawnBetweenStartAndDialIsRespected | #15 |
| explicitEmergencyIsFlaggedImmediatelyMidCall | #11 (flagging; incident handling is Phase 4) |
| medicineNotConfirmedIsAConcernNotAnAssumption | #14 |
| answeredButSilentIsNoResponseAndRetried | connected but no meaningful response |
| seniorCanAskToStopCallsAndItIsFlaggedForTheTeam | opt-out request |
| familyWithoutHealthPermissionSeesStatusButNotSummary | health-data gating |
| simulatorIsStaffOnly | mock tools not reachable by families |
| JobQueue: concurrentWorkersNeverClaimTheSameJob (+3) | #13 for jobs; retries, backoff, dead state |

## What is covered (Phase 3b, MedicationIntegrationTest)
| Test | What it proves |
| --- | --- |
| primaryFamilyMemberManagesMedicinesWithVersionCheck | add / edit / stop; stale edit rejected; medicine names never in the audit log |
| validationAndAccessRules | bad slot and dates rejected; stranger 404; health viewer can read but not edit; no health access → 403; staff need HEALTH_DATA |
| aiAsksAboutEachDueMedicineByNameAndRecordsEachAnswer | AI uses the spoken name, asks only medicines due in that slot, one record per medicine (taken / not taken), check-in needs follow-up naming the missed medicine |
| unclearOrUnaskedMedicineIsNeverAssumedTaken | #14: call ends before the question → "couldn't confirm" |
| doctorStoppedItIsRecordedAsReportedAndFlaggedForVerification | recorded as reported, AI doesn't comment on stopping, flagged |
| unreachableCheckinMarksDueMedicinesUnableToConfirm | no contact → "couldn't confirm" (SYSTEM) |
| familyVerifiedDoseOverridesAiAndIsNotOverwrittenByIt | family entry wins; future dates rejected |

## What is covered (Phase 4a)
| Test | Scenario |
| --- | --- |
| unreachableAlertsFamilyThenEscalatesWhenNobodyResponds | #5, #7: family alerted (no health words), email "not configured", still with family at 19 min, care team at 21 min |
| familyConfirmsSafeResolvesAndLaterEscalationIsANoOp | #6 |
| familyAsksToCallAgainStartsAFollowUpCallAndPostponesEscalation | follow-up call placed, old deadline ignored |
| possibleEmergencyGoesToCareTeamImmediatelyAndOnlyStaffCanClose | #11: critical, escalated at once, family "okay" doesn't close it, staff close needs a note |
| repeatedTriggerAddsToTheSameIncidentAndEscalates | duplicate incident prevention; family alerted once |
| concurrentTriggersCreateExactlyOneIncident | #13: four workers at once → one incident, three "triggered again" events |
| familyCanAskForAVisitDirectly | family-requested welfare visit |
| accessRules | stranger 404, family can't use care-team list, staff without HEALTH_DATA don't see details |
| emailIsMarkedSentOnlyWhenTheProviderAcceptsIt | failure keeps it pending with the error and retries; SENT only after the provider accepts |
| FamilyDashboard (6 tests) | not running / not yet contacted (never safe) / completed with time and medicine counts / unable to verify → confirmed by a person / emergency / no medicine data without health access |

## Browser end-to-end (frontend/e2e)
1. Son registers → adds father → sees "Waiting for consent" and "No calls are being made yet" → creates an invitation link → sister registers from the link and accepts → sister can't see access notes or health notes → admin signs in and records the father's verbal consent → son sees "Check-ins allowed" with the explicit note that this is not a "checked on today" status.
2. Signed-out visitor is redirected to sign in; a stranger opening a parent page gets "not found".
3. Phone simulator: parent doesn't answer → "No answer yet, will try again" → skip the wait → attempt 2 → parent answers and talks in Hinglish → AI asks about sleep and medicine → check-in completed; the son sees the result and the medicine answer, and no "Safe" label anywhere.
4. Phone simulator: parent says "main bathroom mein gir gaya" → flagged as a possible emergency mid-call → appears in the care team's Needs attention list → the son sees "Possible emergency, care team alerted".
5. Son adds "Amlodipine 5mg" said as "BP ki goli" → simulator morning call → AI asks "apni BP ki goli le li?" → parent says she forgot → check-in "Completed, needs follow-up" → son sees "Not taken, said on the check-in call" → son records that he phoned and she took it → shows "Taken (confirmed), recorded by Vikas Gupta".
6. Parent unreachable → care team sees "Waiting for family" → son's dashboard says "Unable to verify" → son opens the alert (sees the care-team deadline and that email is not set up) → "I spoke to them, they're okay" → dashboard says "Confirmed okay by a person".
8. Responder dispatch: son sets the home's map point → care team records consent for calls and home visits → a responder signs up 0.8 km away (on duty is disabled while unverified) → care team verifies with a note → responder goes on duty → son asks for a check → panel shows "Imran S. · 800 m away · Waiting for answer" → responder sees the area but not the address → accepts → address appears with the "not medical help, call 112" banner → son sees "on the way" → arrived → "safe and well" → alert closed as "Safe confirmed by responder".
7. "bachao, seene mein dard hai" → son's dashboard shows "Possible emergency in progress" → care-team console shows it as critical → staff take it, add a note, and can only close it after writing what was confirmed.

Note: registration is rate-limited per IP (default 10 an hour). Start the API with `APP_SECURITY_REGISTRATIONS_PER_IP_PER_HOUR=100` for browser runs, as CI does.

Run: start API (with `APP_BOOTSTRAP_ADMIN_*`) and web, then `E2E_ADMIN_EMAIL=… E2E_ADMIN_PASSWORD=… npx playwright test` in `frontend/`. CI runs the same flow with Chromium.

## The brief's 18 safety scenarios — where they will be tested
| # | Scenario | Phase |
| --- | --- | --- |
| 1–5 | answers / no answer / switched off / network unavailable / all retries fail | 3 (**done**, see above) |
| 6–7 | family acknowledges / doesn't | 4 |
| 8–10 | responder accepts / rejects / wrong address | 5 (**done**, DispatchIntegrationTest + browser test 8) |
| 11 | emergency explicitly reported | 4 |
| 12 | duplicate webhook | 3 (**done**) |
| 13 | two workers process the same incident | 4 (**done**: one open incident per cause; two responders accepting at once → exactly one wins) |
| 14 | medicine not confirmed | 3 (**done**, per medicine) |
| 15 | user withdraws calling consent | 2 and 3 (**done**) |
| 16–17 | AI / telecom provider unavailable | 17 **done**; 16 when an LLM is added (scripted engine has no external dependency) |
| 18 | database connection fails | 4 (job runner resumes; no lost escalations) |
