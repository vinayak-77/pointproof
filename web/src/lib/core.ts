import "server-only";

import type { ApiError } from "./types";

// Server-side only: the admin token never reaches the browser (F2 D5).
const BASE = (process.env.CORE_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

export class CoreError extends Error {
  constructor(
    public readonly status: number,
    public readonly body: ApiError,
  ) {
    super(body.error);
  }
}

export async function core<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const token = process.env.ADMIN_API_TOKEN;
  if (!token) {
    throw new CoreError(500, { error: "ADMIN_API_TOKEN is not set for the web app", details: [] });
  }
  let response: Response;
  try {
    response = await fetch(`${BASE}${path}`, {
      method: init.method ?? "GET",
      headers: {
        Authorization: `Bearer ${token}`,
        ...(init.body === undefined ? {} : { "Content-Type": "application/json" }),
      },
      body: init.body === undefined ? undefined : JSON.stringify(init.body),
      cache: "no-store",
    });
  } catch {
    throw new CoreError(503, { error: "core-api is not reachable", details: [BASE] });
  }
  if (response.status === 204) {
    return undefined as T;
  }
  const text = await response.text();
  const json = text ? JSON.parse(text) : undefined;
  if (!response.ok) {
    throw new CoreError(response.status, json ?? { error: response.statusText, details: [] });
  }
  return json as T;
}

/** For server actions: the error message and details to show, or null when the call worked. */
export async function attempt(fn: () => Promise<unknown>): Promise<ActionResult> {
  try {
    await fn();
    return { ok: true };
  } catch (e) {
    if (e instanceof CoreError) {
      return { ok: false, status: e.status, error: e.body.error, details: e.body.details ?? [], data: e.body.data };
    }
    throw e;
  }
}

export type ActionResult =
  | { ok: true }
  | { ok: false; status: number; error: string; details: string[]; data?: ApiError["data"] };
