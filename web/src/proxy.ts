import { NextResponse, type NextRequest } from "next/server";

// Local-only admin gate until F3 brings real sign-in (F2 D5): HTTP Basic auth on every /admin route.
export function proxy(request: NextRequest) {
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
  matcher: ["/admin", "/admin/:path*"],
};
