import { NextResponse, type NextRequest } from "next/server";

import { secureCookies } from "@/lib/cookies";
import { accessExpiresWithin } from "@/lib/jwt";

const ACCESS = "pp_access";
const REFRESH = "pp_refresh";
const CORE = (process.env.CORE_API_URL ?? "http://localhost:8080").replace(/\/$/, "");

// Two gates. /admin: HTTP Basic auth (F2 D5). Signed-in app pages: a session, refreshed here when the access token
// has less than a minute left (F3 D7). Proxy is the one place that can both read and rewrite cookies before a page.
export async function proxy(request: NextRequest) {
  if (request.nextUrl.pathname.startsWith("/admin")) return admin(request);
  return session(request);
}

async function session(request: NextRequest) {
  const access = request.cookies.get(ACCESS)?.value;
  const refresh = request.cookies.get(REFRESH)?.value;
  if (access && !accessExpiresWithin(access, 60)) return NextResponse.next();
  if (!refresh) return toSignIn(request);

  let response: Response;
  try {
    response = await fetch(`${CORE}/api/v1/auth/refresh`, {
      method: "POST",
      headers: { Authorization: `Bearer ${process.env.WEB_API_TOKEN ?? ""}`, "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: refresh }),
      cache: "no-store",
    });
  } catch {
    // core-api is down: let the page render its own error rather than signing the user out.
    return NextResponse.next();
  }
  if (response.status === 409) {
    // Another request from this browser rotated the token a moment ago and carries the new cookies (F3 D3).
    return NextResponse.next();
  }
  if (!response.ok) {
    const out = toSignIn(request);
    out.cookies.delete(ACCESS);
    out.cookies.delete(REFRESH);
    return out;
  }
  const s = (await response.json()) as {
    access_token: string;
    access_expires_at: string;
    refresh_token: string;
    refresh_expires_at: string;
  };
  // The page rendering this request must see the new access token too, so set it on the request and the response.
  request.cookies.set(ACCESS, s.access_token);
  request.cookies.set(REFRESH, s.refresh_token);
  const out = NextResponse.next({ request });
  const base = { httpOnly: true, secure: secureCookies(), sameSite: "lax" as const, path: "/" };
  out.cookies.set(ACCESS, s.access_token, { ...base, expires: new Date(s.access_expires_at) });
  out.cookies.set(REFRESH, s.refresh_token, { ...base, expires: new Date(s.refresh_expires_at) });
  return out;
}

function toSignIn(request: NextRequest) {
  const url = request.nextUrl.clone();
  url.pathname = "/signin";
  url.search = `?next=${encodeURIComponent(request.nextUrl.pathname + request.nextUrl.search)}`;
  return NextResponse.redirect(url);
}

function admin(request: NextRequest) {
  const user = process.env.ADMIN_UI_USER;
  const password = process.env.ADMIN_UI_PASSWORD;
  if (user && password && authorised(request.headers.get("authorization"), user, password)) {
    return NextResponse.next();
  }
  return new NextResponse("Sign in to use the PointProof admin.", {
    status: 401,
    headers: { "WWW-Authenticate": 'Basic realm="PointProof admin", charset="UTF-8"' },
  });
}

function authorised(header: string | null, user: string, password: string): boolean {
  if (!header?.startsWith("Basic ")) {
    return false;
  }
  let decoded: string;
  try {
    decoded = atob(header.slice(6));
  } catch {
    return false;
  }
  return safeEqual(decoded, `${user}:${password}`);
}

/** Compares without stopping at the first different character. */
function safeEqual(a: string, b: string): boolean {
  let diff = a.length ^ b.length;
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  }
  return diff === 0;
}

export const config = {
  matcher: [
    "/admin",
    "/admin/:path*",
    "/wallet",
    "/wallet/:path*",
    "/ask",
    "/ask/:path*",
    "/statements",
    "/statements/:path*",
    "/advisor",
    "/notifications",
    "/account",
  ],
};
