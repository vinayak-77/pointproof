"use server";

import { cookies } from "next/headers";
import { redirect } from "next/navigation";

import { CoreError } from "@/lib/core";
import { REFRESH_COOKIE, authCore, clearSession, userCore } from "@/lib/session";

export async function signOut() {
  const refresh = (await cookies()).get(REFRESH_COOKIE)?.value;
  if (refresh) {
    try {
      await authCore("logout", { refresh_token: refresh });
    } catch (e) {
      if (!(e instanceof CoreError)) throw e;
      // Signing out locally still happens; the refresh token expires on its own.
    }
  }
  await clearSession();
  redirect("/");
}

export async function deleteAccount() {
  await userCore("/api/v1/me", { method: "DELETE" }, "/account");
  await clearSession();
  redirect("/signin?deleted=1");
}
