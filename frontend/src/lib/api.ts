"use client";

export type Role = "FAMILY" | "SENIOR" | "RESPONDER" | "OPS_AGENT" | "ADMIN";
export type User = {
  id: string; fullName: string; email: string | null; phone: string | null; role: Role;
  staffPermissions: string[]; preferredLanguage: string;
};
export type SeniorStatus = "PENDING_CONSENT" | "ACTIVE" | "PAUSED" | "INACTIVE";
export type SeniorSummary = {
  id: string; fullName: string; preferredName: string; honorific: string | null; city: string;
  preferredLanguage: string; status: SeniorStatus; riskTier: string; myRelationship: string | null; iAmPrimary: boolean;
};
export type Address = {
  line1: string; line2?: string | null; locality?: string | null; city: string; state: string; postalCode: string;
  latitude?: number | null; longitude?: number | null;
};
export type MyAccess = {
  relationship: string | null; isPrimary: boolean; canViewHealth: boolean; canManageMedications: boolean;
  canManageSchedule: boolean; canManageFamily: boolean; receivesAlerts: boolean; staff: boolean;
};
export type SeniorDetail = {
  id: string; fullName: string; preferredName: string; honorific: string | null; dateOfBirth: string | null;
  gender: string | null; phone: string; altPhone: string | null; preferredLanguage: string; timezone: string;
  address: Address; accessNotes: string | null; riskTier: string; status: SeniorStatus; createdAt: string;
  updatedAt: string; version: number; myAccess: MyAccess;
};
export type FamilyMember = {
  relationshipId: string; userId: string; fullName: string; email: string | null; phone: string | null;
  relationship: string; isPrimary: boolean; canViewHealth: boolean; canManageMedications: boolean;
  canManageSchedule: boolean; canManageFamily: boolean; receivesAlerts: boolean; alertPriority: number; version: number;
};
export type Invitation = {
  id: string; email: string | null; phone: string | null; relationship: string; state: string;
  canViewHealth: boolean; canManageMedications: boolean; canManageSchedule: boolean; canManageFamily: boolean;
  receivesAlerts: boolean; createdAt: string; expiresAt: string;
};
export type EmergencyContact = {
  id: string; name: string; phone: string; relationship: string; trustedLocalContact: boolean; hasKeyAccess: boolean;
  priority: number; notes: string | null; consentObtainedAt: string | null;
};
export type HealthProfile = {
  seniorId: string; conditionsSummary: string | null; mobilityNotes: string | null; allergiesNotes: string | null;
  primaryDoctorName: string | null; primaryDoctorPhone: string | null; bloodGroup: string | null;
  updatedAt: string | null; version: number | null;
};
export type ConsentOverview = {
  seniorId: string; seniorStatus: SeniorStatus;
  current: { purpose: string; status: string; since: string | null }[];
  history: {
    id: string; purpose: string; status: string; grantedByType: string; method: string; evidenceRef: string;
    scriptVersion: string | null; guardianName: string | null; notes: string | null; recordedBy: string; recordedAt: string;
  }[];
};

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string,
              public fieldErrors: { field: string; message: string }[] = []) {
    super(message);
  }
}

async function request<T>(url: string, method: string, body?: unknown): Promise<T> {
  let res: Response;
  try {
    res = await fetch(url, {
      method,
      headers: { "Content-Type": "application/json", "x-carecircle-csrf": "1" },
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: "no-store",
    });
  } catch {
    throw new ApiError(0, "NETWORK", "You appear to be offline. Check your connection and try again.");
  }
  if (res.status === 204) return undefined as T;
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    // 502/503/504 with no API body = the server did not answer in time (the free test server
    // takes about 2 minutes to wake up). Say so instead of a vague error.
    if (!data?.message && (res.status === 502 || res.status === 503 || res.status === 504)) {
      throw new ApiError(res.status, "SERVER_STARTING",
          "The server is starting up. Please wait a minute and try again.");
    }
    throw new ApiError(res.status, data?.code ?? "ERROR", data?.message ?? "Something went wrong", data?.fieldErrors ?? []);
  }
  return data as T;
}

export const api = {
  get: <T>(path: string) => request<T>(`/bff/api${path}`, "GET"),
  post: <T>(path: string, body?: unknown) => request<T>(`/bff/api${path}`, "POST", body ?? {}),
  put: <T>(path: string, body: unknown) => request<T>(`/bff/api${path}`, "PUT", body),
  patch: <T>(path: string, body: unknown) => request<T>(`/bff/api${path}`, "PATCH", body),
  del: (path: string) => request<void>(`/bff/api${path}`, "DELETE"),
};

export const auth = {
  login: (identifier: string, password: string) =>
    request<{ user: User }>("/bff/auth/login", "POST", { identifier, password }),
  register: (fullName: string, email: string, password: string) =>
    request<{ user: User }>("/bff/auth/register", "POST", { fullName, email, password }),
  registerResponder: (b: { fullName: string; email: string; phone: string; password: string; city: string;
    kind: string; organisationName: string | null; hasVehicle: boolean }) =>
    request<{ user: User }>("/bff/auth/register-responder", "POST", b),
  requestPasswordReset: (email: string) =>
    request<{ message: string }>("/bff/auth/password-reset-request", "POST", { email }),
  confirmPasswordReset: (token: string, newPassword: string) =>
    request<void>("/bff/auth/password-reset-confirm", "POST", { token, newPassword }),
  passwordResetAvailability: () =>
    request<{ emailAvailable: boolean | null }>("/bff/auth/password-reset-availability", "GET"),
  logout: () => request<void>("/bff/auth/logout", "POST", {}),
  session: () => request<{ user: User | null }>("/bff/auth/session", "POST", {}),
};

export const RELATIONSHIPS = [
  "SON", "DAUGHTER", "SPOUSE", "SIBLING", "GRANDCHILD", "RELATIVE", "FRIEND", "NEIGHBOUR", "GUARDIAN", "OTHER",
] as const;

export function label(s: string) {
  return s.charAt(0) + s.slice(1).toLowerCase().replaceAll("_", " ");
}

export type CheckinView = {
  id: string; seniorId: string; seniorName: string; slot: string; scheduledFor: string; state: string;
  stateChangedAt: string; attemptsMade: number; note: string | null; needsAttention: boolean;
  attentionResolvedAt: string | null;
  attempts: { attemptNumber: number; requestedAt: string | null; answeredAt: string | null; endedAt: string | null; durationSeconds: number | null; outcome: string | null }[];
  summary: string | null; wellbeing: string | null; medicines: string | null; helpRequested: boolean;
  concerns: string[]; distressDetected: boolean; summaryHidden: boolean;
};
export type ScheduleView = { id: string; slot: string; localTime: string; daysOfWeek: number[]; enabled: boolean; version: number };
export type SimCall = {
  callId: string; checkinId: string; seniorId: string; seniorName: string; phone: string; language: string; slot: string;
  attemptNumber: number; requestedAt: string; answeredAt: string | null; conversationStarted: boolean;
};
export type ConversationTurn = { aiText: string; ended: boolean; emergency: boolean; matchedPhrases: string[] };

/** Plain-language check-in states. None of them says "safe". */
export const CHECKIN_STATE: Record<string, { text: string; tone: "ok" | "warn" | "bad" | "neutral" }> = {
  SCHEDULED: { text: "Planned", tone: "neutral" },
  CALLING: { text: "Calling now", tone: "neutral" },
  IN_CONVERSATION: { text: "On the call", tone: "neutral" },
  RETRY_WAIT: { text: "No answer yet, will try again", tone: "warn" },
  COMPLETED: { text: "Check-in completed", tone: "ok" },
  COMPLETED_WITH_CONCERN: { text: "Completed, needs follow-up", tone: "warn" },
  EMERGENCY_FLAGGED: { text: "Possible emergency, care team alerted", tone: "bad" },
  UNREACHABLE: { text: "Could not reach, care team following up", tone: "bad" },
  SKIPPED_NO_CONSENT: { text: "Not called (no consent)", tone: "neutral" },
  SKIPPED_PAUSED: { text: "Not called (calls paused)", tone: "neutral" },
};

export function formatTime(iso: string | null) {
  if (!iso) return "";
  return new Date(iso).toLocaleString(undefined, { weekday: "short", hour: "numeric", minute: "2-digit", day: "numeric", month: "short" });
}

export type Medication = {
  id: string; name: string; spokenName: string | null; dosageText: string | null; instructions: string | null;
  prescriberName: string | null; prescriberPhone: string | null; slots: string[]; startDate: string; endDate: string | null;
  status: "ACTIVE" | "STOPPED"; stoppedReason: string | null; updatedAt: string; version: number;
};
export type DoseRecord = {
  id: string; medicationId: string; medicationName: string; doseDate: string; slot: string; status: string;
  source: "AI_CALL" | "FAMILY" | "STAFF" | "SYSTEM"; recordedByName: string | null; note: string | null; recordedAt: string;
};
/** Plain words for dose answers. Nothing here is ever inferred from a reminder being sent. */
export const DOSE_STATUS: Record<string, { text: string; tone: "ok" | "warn" | "bad" | "neutral" }> = {
  TAKEN_CONFIRMED: { text: "Taken (confirmed)", tone: "ok" },
  NOT_TAKEN: { text: "Not taken", tone: "bad" },
  UNSURE: { text: "Not sure", tone: "warn" },
  SKIPPED_PER_DOCTOR: { text: "Skipped, doctor's instruction (as reported)", tone: "warn" },
  UNABLE_TO_CONFIRM: { text: "Couldn't confirm", tone: "warn" },
};

export type Safety = { code: string; text: string; at: string | null };
export type SeniorToday = {
  seniorId: string; name: string; accountStatus: SeniorStatus; safety: Safety; checkinsCompleted: number; checkinsRemaining: number;
  medicines: { confirmed: number; answered: number; due: number } | null; activeAlerts: number; lastInteractionAt: string | null;
  nextCheckinAt: string | null; timeline: { at: string; kind: string; text: string }[];
};
/** Each safety state has its own look. Only CONFIRMED_SAFE (a person confirmed) uses the word "okay". */
export const SAFETY_TONE: Record<string, "ok" | "warn" | "bad" | "neutral"> = {
  CONFIRMED_SAFE: "ok", CHECKIN_COMPLETED: "ok", NOT_YET_CONTACTED: "neutral", NOT_ACTIVE: "neutral",
  UNABLE_TO_VERIFY: "warn", HUMAN_ASSISTANCE_REQUESTED: "warn", EMERGENCY_IN_PROGRESS: "bad",
};
export const SAFETY_LABEL: Record<string, string> = {
  CONFIRMED_SAFE: "Confirmed okay by a person", CHECKIN_COMPLETED: "Check-in completed", NOT_YET_CONTACTED: "Not yet contacted today",
  NOT_ACTIVE: "Check-ins not running", UNABLE_TO_VERIFY: "Unable to verify", HUMAN_ASSISTANCE_REQUESTED: "Help requested",
  EMERGENCY_IN_PROGRESS: "Possible emergency in progress",
};
export type IncidentSummary = {
  id: string; reference: string; seniorId: string; seniorName: string; category: string; priority: string; status: string;
  triggerSource: string; createdAt: string; escalateAt: string | null; escalatedAt: string | null; familyResponse: string | null;
  familyResponseAt: string | null; assignedToName: string | null; resolvedAt: string | null; resolutionOutcome: string | null;
};
export type IncidentDetail = {
  incident: IncidentSummary; detail: string | null; detailHidden: boolean; resolutionNote: string | null;
  timeline: { at: string; actor: string; type: string; note: string | null }[];
  deliveries: { recipientName: string; channel: string; status: string; lastError: string | null; sentAt: string | null; readAt: string | null }[];
  city: string; phone: string; dispatchStatus: string; dispatch: OfferView[];
};
/** One responder request on an incident. Distance is straight-line from the responder's last reported location. */
export type OfferView = {
  id: string; wave: number; rank: number; responderName: string; responderPhone: string | null; distanceMeters: number;
  status: string; offeredAt: string; expiresAt: string; respondedAt: string | null; arrivedAt: string | null;
  completedAt: string | null; outcome: string | null; outcomeNote: string | null; reason: string | null;
};
export type ResponderProfile = {
  id: string; fullName: string; phone: string; city: string; verificationStatus: string; verificationNote: string | null;
  serviceRadiusKm: number; available: boolean; latitude: number | null; longitude: number | null;
  locationAccuracyM: number | null; locationUpdatedAt: string | null; locationFresh: boolean;
  kind: "PERSON" | "HOSPITAL"; organisationName: string | null; hasVehicle: boolean;
};
export type VisitView = {
  id: string; status: string; reason: string; priority: string; area: string; distanceMeters: number; etaMinutesEstimate: number;
  offeredAt: string; expiresAt: string; respondedAt: string | null; arrivedAt: string | null; completedAt: string | null;
  outcome: string | null; seniorName: string | null; addressLine1: string | null; addressLine2: string | null;
  accessNotes: string | null; seniorPhone: string | null; emergencyNote: string;
};
export type ResponderAdminView = {
  id: string; fullName: string; email: string | null; phone: string; city: string; verificationStatus: string;
  verificationNote: string | null; verifiedByName: string | null; verifiedAt: string | null; available: boolean;
  locationUpdatedAt: string | null; createdAt: string; completedVisits: number;
  kind: "PERSON" | "HOSPITAL"; organisationName: string | null; hasVehicle: boolean;
};
export function distanceText(m: number) {
  return m < 1000 ? `${Math.round(m / 10) * 10} m` : `${(m / 1000).toFixed(1)} km`;
}
/** Where each role lands after signing in. */
export function homeFor(role: Role | undefined) {
  if (role === "ADMIN") return "/owner";
  if (role === "OPS_AGENT") return "/ops";
  if (role === "RESPONDER") return "/responder";
  if (role === "FAMILY") return "/home";
  return "/family";
}
export type InboxItem = { id: string; seniorId: string | null; incidentId: string | null; kind: string; title: string; body: string; createdAt: string; readAt: string | null };

export type SosNeed = "ANYONE" | "HOSPITAL_RIDE" | "AMBULANCE";
export type SosHelper = {
  name: string; kind: "PERSON" | "HOSPITAL"; phone: string; hasVehicle: boolean; distanceMeters: number; etaMinutesEstimate: number | null;
  latitude: number | null; longitude: number | null; locationUpdatedAt: string | null; acceptedAt: string; arrivedAt: string | null;
};
export type SosView = {
  id: string; reference: string; status: "SEARCHING" | "ASSIGNED" | "ARRIVED" | "TO_HOSPITAL" | "NO_HELPER" | "COMPLETED" | "CANCELLED";
  source: "SELF" | "FAMILY" | "SENIOR_BUTTON"; need: SosNeed; personName: string; seniorId: string | null; incidentId: string | null;
  latitude: number | null; longitude: number | null; locationSource: "DEVICE" | "HOME" | null; createdAt: string; searchUntil: string;
  askedPeople: number; askedHospitals: number; safetyCode: string | null; helper: SosHelper | null; hospitalName: string | null;
  outcome: string | null; endedAt: string | null; contactPhone: string | null;
};
export type SosButtonView = { personName: string; current: SosView | null };
export type SosButtonStatus = { active: boolean; createdAt: string | null; lastOpenedAt: string | null };
export type HelperJob = {
  id: string; status: string; need: SosNeed; forSenior: boolean; area: string | null; distanceMeters: number; etaMinutesEstimate: number;
  offeredAt: string; acceptedAt: string | null; arrivedAt: string | null; endedAt: string | null; personName: string | null;
  latitude: number | null; longitude: number | null; address: string | null; accessNotes: string | null; contactPhone: string | null;
  safetyCode: string | null; hospitalName: string | null;
};
export type DevicePoint = { latitude: number; longitude: number; accuracyM: number };

/** The parent's no-login button. The link's token travels in the body, never in a URL that gets logged. */
export const sosButton = (action: "view" | "start" | "cancel" | "find-another", body: unknown) =>
  request<SosButtonView>(`/bff/sos-button/${action}`, "POST", body);

/** Where this phone is, or null if it can't tell in time. Never throws: help must not wait for GPS. */
export function devicePoint(timeoutMs: number): Promise<DevicePoint | null> {
  return new Promise((done) => {
    if (typeof navigator === "undefined" || !navigator.geolocation) return done(null);
    const giveUp = setTimeout(() => done(null), timeoutMs + 500); // the permission question has no timeout of its own
    navigator.geolocation.getCurrentPosition(
      (p) => { clearTimeout(giveUp); done({ latitude: p.coords.latitude, longitude: p.coords.longitude, accuracyM: Math.round(p.coords.accuracy) }); },
      () => { clearTimeout(giveUp); done(null); },
      { enableHighAccuracy: true, timeout: timeoutMs, maximumAge: 30000 });
  });
}
export const directionsUrl = (lat: number, lng: number) => `https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}`;

export type AccountKind = "FAMILY" | "HELPER" | "HOSPITAL" | "TEAM";
export type OwnerOverview = {
  families: number; parents: number; parentsWithCalls: number; helpers: number; helpersVerified: number; helpersPending: number;
  hospitals: number; hospitalsVerified: number; hospitalsPending: number; onDuty: number; team: number; blocked: number;
  newThisWeek: number; liveEmergencies: number; openAlerts: number;
};
export type Account = {
  id: string; kind: AccountKind; role: Role; fullName: string; email: string | null; phone: string | null; status: "ACTIVE" | "SUSPENDED";
  createdAt: string; lastLoginAt: string | null; self: boolean;
  parents: { id: string; name: string; city: string; relationship: string; primary: boolean; status: SeniorStatus }[];
  helper: {
    responderId: string; organisationName: string | null; city: string; verificationStatus: string; verificationNote: string | null;
    verifiedByName: string | null; verifiedAt: string | null; onDuty: boolean; hasVehicle: boolean; completedJobs: number;
  } | null;
};
export type AccountPage = { items: Account[]; total: number; page: number; pageSize: number };
export type DeletionPreview = {
  id: string; fullName: string; blockers: { text: string; link: string }[]; parentsErased: { id: string; name: string }[];
  handOvers: { parentId: string; parentName: string; newPrimaryName: string }[];
};

export type Mood = "HAPPY" | "NEUTRAL" | "SAD" | "STRESSED" | "ANXIOUS" | "LONELY";
export type MoodEntry = { id: string; mood: Mood; note: string | null; createdAt: string };
export type WellnessView = { consented: boolean; consentedAt: string | null; moods: MoodEntry[] };
/** "support" only decides which help to show the writer. It is not stored and nobody else is told. */
export type MoodSaved = { entry: MoodEntry; support: "CRISIS" | "EMERGENCY" | null };
/** The privacy note a person agrees to in components/mood.tsx. Change both together, and the API's copy. */
export const WELLNESS_NOTICE_VERSION = "2026-12";

export type ScreenMinutes = { socialMinutes: number; reelsMinutes: number | null };
export type Habit = { id: string; name: string; doneDays: string[] };
export type SmallTask = { id: string; title: string; done: boolean };
export type Week = {
  from: string; to: string; habitTicks: number; tasksDone: number; focusMinutes: number;
  screenDays: number; averageSocialMinutes: number | null; averageReelsMinutes: number | null;
};
/** Days are India calendar days. "days" is the last seven, oldest first; "weeks" the last four, newest first. */
export type BreakFreeView = {
  consented: boolean; consentedAt: string | null; today: string; days: string[]; habits: Habit[]; tasks: SmallTask[];
  focusMinutesToday: number; screenGoal: ScreenMinutes | null; screen: (ScreenMinutes & { day: string })[]; weeks: Week[];
};
/** The privacy note a person agrees to in components/breakfree.tsx. Change both together, and the API's copy. */
export const BREAKFREE_NOTICE_VERSION = "2026-12";
