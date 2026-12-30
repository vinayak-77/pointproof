import { describe, expect, it, vi } from "vitest";

vi.mock("server-only", () => ({}));
vi.mock("next/headers", () => ({ cookies: vi.fn() }));
vi.mock("next/navigation", () => ({ redirect: vi.fn() }));

const { safeNext } = await import("./session");
const { accessExpiresWithin } = await import("./jwt");

describe("safeNext", () => {
  it("keeps local paths and refuses other sites", () => {
    expect(safeNext("/wallet/add?q=hdfc")).toBe("/wallet/add?q=hdfc");
    expect(safeNext("https://evil.example")).toBe("/wallet");
    expect(safeNext("//evil.example")).toBe("/wallet");
    expect(safeNext("/\\evil.example")).toBe("/wallet");
    expect(safeNext("/wallet\\add")).toBe("/wallet");
    expect(safeNext("/wallet/add?q=a b")).toBe("/wallet");
    expect(safeNext("/wallet/add?q=a%20b")).toBe("/wallet/add?q=a%20b");
    expect(safeNext("/\t/evil.example")).toBe("/wallet");
    expect(safeNext("/wallet\n")).toBe("/wallet");
    expect(safeNext(null)).toBe("/wallet");
  });
});

describe("accessExpiresWithin", () => {
  const token = (exp: number) =>
    `x.${Buffer.from(JSON.stringify({ exp })).toString("base64url")}.y`;
  it("reads exp without trusting the token", () => {
    const now = 1_800_000_000_000;
    expect(accessExpiresWithin(token(now / 1000 + 600), 60, now)).toBe(false);
    expect(accessExpiresWithin(token(now / 1000 + 30), 60, now)).toBe(true);
    expect(accessExpiresWithin("garbage", 60, now)).toBe(true);
  });
});
