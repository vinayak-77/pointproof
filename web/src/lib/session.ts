import "server-only";

import { cookies } from "next/headers";
import { redirect } from "next/navigation";

import { secureCookies } from "./cookies";
import { CoreError } from "./core";
import { publicCore } from "./public";

// Signed-in sessions (F3). core-api issues an access token (15 minutes) and a refresh token (30 days); the web server
// keeps both in httpOnly cookies, so page JavaScript can never read them. src/proxy.ts refreshes the access token.

export const ACCESS_COOKIE = "pp_access";
export const REFRESH_COOKIE = "pp_refresh";

export type SessionResponse = {
  access_token: string;
  access_expires_at: string;
  refresh_token: string;
  refresh_expires_at: string;
  user: { id: number; email: string; created_at: string };
};

const BASE = (process.env.CORE_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

export function cookieOptions(expiresAt: string) {
  return {
    httpOnly: true,
    secure: secureCookies(),
    sameSite: "lax" as const,
    path: "/",
    expires: new Date(expiresAt),
  };
}

/** Stores a new session in cookies. Only server actions and route handlers may call this. */
export async function saveSession(session: SessionResponse) {
  const jar = await cookies();
  jar.set(ACCESS_COOKIE, session.access_token, cookieOptions(session.access_expires_at));
  jar.set(REFRESH_COOKIE, session.refresh_token, cookieOptions(session.refresh_expires_at));
}

export async function clearSession() {
  const jar = await cookies();
  jar.delete(ACCESS_COOKIE);
  jar.delete(REFRESH_COOKIE);
}

/** Calls a /api/v1/me endpoint as the signed-in user; sends them to sign in when there is no valid session. */
/** {@code body} is sent as JSON, or as multipart when it is FormData (statement uploads, F7). */
export async function userCore<T>(path: string, init: { method?: string; body?: unknown } = {}, next = "/wallet"): Promise<T> {
  const token = (await cookies()).get(ACCESS_COOKIE)?.value;
  if (!token) redirect(`/signin?next=${encodeURIComponent(next)}`);
  let response: Response;
  try {
    response = await fetch(`${BASE}${path}`, {
      method: init.method ?? "GET",
      headers: {
        Authorization: `Bearer ${token}`,
        ...(init.body === undefined || init.body instanceof FormData ? {} : { "Content-Type": "application/json" }),
      },
      body: init.body === undefined ? undefined : init.body instanceof FormData ? init.body : JSON.stringify(init.body),
      cache: "no-store",
    });
  } catch {
    throw new CoreError(503, { error: "core-api is not reachable", details: [] });
  }
  if (response.status === 401) redirect(`/signin?next=${encodeURIComponent(next)}`);
  if (response.status === 204) return undefined as T;
  const text = await response.text();
  const json = text ? JSON.parse(text) : undefined;
  if (!response.ok) throw new CoreError(response.status, json ?? { error: response.statusText, details: [] });
  return json as T;
}

/** Sign-in calls go through the web token (core-api refuses them from anyone else). */
export function authCore<T>(path: string, body: unknown, clientIp?: string | null): Promise<T> {
  return publicCore<T>(`/api/v1/auth/${path}`, { method: "POST", body, clientIp });
}

/** A local path to return to after sign-in; anything else (another site, a protocol-relative URL) becomes /wallet. */
export function safeNext(next: string | null | undefined): string {
  if (!next || !next.startsWith("/") || next.startsWith("//") || next.startsWith("/\\")) return "/wallet";
  return next;
}
