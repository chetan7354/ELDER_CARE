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
  logout: () => request<void>("/bff/auth/logout", "POST", {}),
  session: () => request<{ user: User | null }>("/bff/auth/session", "POST", {}),
};

export const RELATIONSHIPS = [
  "SON", "DAUGHTER", "SPOUSE", "SIBLING", "GRANDCHILD", "RELATIVE", "FRIEND", "NEIGHBOUR", "GUARDIAN", "OTHER",
] as const;

export function label(s: string) {
  return s.charAt(0) + s.slice(1).toLowerCase().replaceAll("_", " ");
}
