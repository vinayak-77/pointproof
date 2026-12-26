// Session cookies are https-only in a production build. PointProof on localhost (infra/local) runs that build on plain
// http, where Safari drops https-only cookies, so it sets LOCAL_HTTP=true. Never set it on a server.
export function secureCookies(env: Record<string, string | undefined> = process.env): boolean {
  return env.NODE_ENV === "production" && env.LOCAL_HTTP !== "true";
}
