import { expect, test } from "vitest";

import { secureCookies } from "./cookies";

test("cookies are https-only in production unless the localhost setup says otherwise", () => {
  expect(secureCookies({ NODE_ENV: "production" })).toBe(true);
  expect(secureCookies({ NODE_ENV: "production", LOCAL_HTTP: "false" })).toBe(true);
  expect(secureCookies({ NODE_ENV: "production", LOCAL_HTTP: "true" })).toBe(false);
  expect(secureCookies({ NODE_ENV: "development" })).toBe(false);
});
