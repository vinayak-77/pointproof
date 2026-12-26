import { cookies } from "next/headers";

import { ACCESS_COOKIE } from "@/lib/session";

// F6: the browser posts a question here; this passes it to core-api with the user's access token (kept in an
// httpOnly cookie, so page JavaScript never sees it) and streams core-api's Server-Sent Events straight back.
const BASE = (process.env.CORE_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

export async function POST(request: Request) {
  const token = (await cookies()).get(ACCESS_COOKIE)?.value;
  if (!token) return Response.json({ error: "sign in again", details: [] }, { status: 401 });
  let body: { conversation_id?: unknown; message?: unknown };
  try {
    body = await request.json();
  } catch {
    return Response.json({ error: "send a question", details: [] }, { status: 400 });
  }
  const payload = {
    conversation_id: typeof body.conversation_id === "number" ? body.conversation_id : null,
    message: typeof body.message === "string" ? body.message : "",
  };
  let core: Response;
  try {
    core = await fetch(`${BASE}/api/v1/me/chat`, {
      method: "POST",
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json", Accept: "text/event-stream" },
      body: JSON.stringify(payload),
      cache: "no-store",
    });
  } catch {
    return Response.json({ error: "PointProof is not reachable right now", details: [] }, { status: 503 });
  }
  const type = core.headers.get("content-type") ?? "";
  if (core.ok && type.startsWith("text/event-stream") && core.body) {
    return new Response(core.body, {
      headers: { "Content-Type": "text/event-stream", "Cache-Control": "no-store", "X-Accel-Buffering": "no" },
    });
  }
  const text = await core.text();
  let json: unknown;
  try {
    json = text ? JSON.parse(text) : undefined;
  } catch {
    json = undefined;
  }
  return Response.json(json ?? { error: core.statusText || "something went wrong", details: [] }, {
    status: core.ok ? 502 : core.status,
  });
}
