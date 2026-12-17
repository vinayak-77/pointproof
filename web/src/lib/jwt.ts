// Reads a JWT's expiry without checking its signature. Used only to decide when to refresh: core-api checks every
// token it receives, so a forged exp gains nothing.
export function accessExpiresWithin(token: string, seconds: number, now = Date.now()): boolean {
  try {
    const payload = token.split(".")[1];
    if (!payload) return true;
    const base64 = payload.replace(/-/g, "+").replace(/_/g, "/");
    const { exp } = JSON.parse(atob(base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), "="))) as { exp?: number };
    return typeof exp !== "number" || exp * 1000 - now < seconds * 1000;
  } catch {
    return true;
  }
}
