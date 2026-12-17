import "server-only";

import { CoreError } from "./core";

// Server-side calls to core-api's public endpoints for the card pages (F4).
// The web token (WEB_API_TOKEN) is what lets core-api trust the X-Client-Ip header, so reports are rate limited per
// visitor rather than per web server. It never reaches the browser.
const BASE = (process.env.CORE_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

export async function publicCore<T>(
  path: string,
  init: { method?: string; body?: unknown; clientIp?: string | null } = {},
): Promise<T> {
  const token = process.env.WEB_API_TOKEN;
  const headers: Record<string, string> = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (token && init.clientIp) headers["X-Client-Ip"] = init.clientIp.slice(0, 64);
  if (init.body !== undefined) headers["Content-Type"] = "application/json";
  let response: Response;
  try {
    response = await fetch(`${BASE}${path}`, {
      method: init.method ?? "GET",
      headers,
      body: init.body === undefined ? undefined : JSON.stringify(init.body),
      cache: "no-store",
    });
  } catch {
    throw new CoreError(503, { error: "core-api is not reachable", details: [] });
  }
  const text = await response.text();
  const json = text ? JSON.parse(text) : undefined;
  if (!response.ok) {
    throw new CoreError(response.status, json ?? { error: response.statusText, details: [] });
  }
  return json as T;
}

/** The visitor's address as the first proxy saw it: the left-most x-forwarded-for entry, else x-real-ip. */
export function clientIpFrom(headers: Headers): string | null {
  const forwarded = headers.get("x-forwarded-for");
  if (forwarded) {
    const first = forwarded.split(",")[0]?.trim();
    if (first) return first;
  }
  return headers.get("x-real-ip");
}
