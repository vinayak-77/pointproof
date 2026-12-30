"use client";

import Script from "next/script";
import { useEffect, useRef, useState, useTransition } from "react";

import { button, input, label } from "@/components/ui";

import { checkCode, googleSignIn, sendCode } from "./actions";

type GoogleId = {
  accounts: {
    id: {
      initialize(options: { client_id: string; callback: (r: { credential: string }) => void }): void;
      renderButton(el: HTMLElement, options: Record<string, string | number>): void;
    };
  };
};

type Props = { next: string; googleClientId: string | null; codeInLog?: boolean };

export function SignInForm({ next, googleClientId, codeInLog = false }: Props) {
  const [step, setStep] = useState<"email" | "code">("email");
  const [email, setEmail] = useState("");
  const [code, setCode] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [pending, start] = useTransition();
  const googleButton = useRef<HTMLDivElement>(null);
  const [googleReady, setGoogleReady] = useState(false);

  useEffect(() => {
    const google = (window as unknown as { google?: GoogleId }).google;
    if (!googleReady || !googleClientId || !google || !googleButton.current) return;
    google.accounts.id.initialize({
      client_id: googleClientId,
      callback: (r) =>
        start(async () => {
          const result = await googleSignIn(r.credential, next);
          if (!result.ok) setError(result.error);
        }),
    });
    google.accounts.id.renderButton(googleButton.current, { theme: "outline", size: "large", text: "signin_with", width: Math.min(320, googleButton.current.clientWidth) });
  }, [googleReady, googleClientId, next]);

  function submitEmail(e: React.FormEvent) {
    e.preventDefault();
    if (pending) return;
    setError(null);
    start(async () => {
      const result = await sendCode(email);
      if (result.ok) setStep("code");
      else setError(result.error);
    });
  }

  function submitCode(e: React.FormEvent) {
    e.preventDefault();
    if (pending || code.length !== 6) return;
    setError(null);
    start(async () => {
      const result = await checkCode(email, code, next);
      if (result && !result.ok) setError(result.error);
    });
  }

  return (
    <div className="mt-8">
      {step === "email" ? (
        <form onSubmit={submitEmail} className="space-y-3">
          <label htmlFor="email" className={label}>
            Email
          </label>
          <input
            id="email"
            type="email"
            readOnly={pending}
            autoComplete="email"
            required
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            className={input}
          />
          <button type="submit" disabled={pending} className={`${button.primary} w-full`}>
            {pending ? "Sending…" : codeInLog ? "Get a code" : "Email me a code"}
          </button>
        </form>
      ) : (
        <form onSubmit={submitCode} className="space-y-3">
          <p role="status" className="text-sm text-ink-2">
            {codeInLog ? "The code is ready for " : "We sent a code to "}
            <span className="wrap-anywhere text-ink">{email}</span>. Use the latest code within ten minutes.
          </p>
          <label htmlFor="code" className={label}>
            6-digit code
          </label>
          <input
            id="code"
            inputMode="numeric"
            autoFocus
            readOnly={pending}
            onPaste={(event) => {
              event.preventDefault();
              if (pending) return;
              const digits = event.clipboardData.getData("text").replace(/[\s-]/g, "");
              if (/^[0-9]{6}$/.test(digits)) {
                setError(null);
                setCode(digits);
              } else {
                setError("Paste a 6-digit code.");
              }
            }}
            autoComplete="one-time-code"
            pattern="\d{6}"
            maxLength={6}
            required
            value={code}
            onChange={(e) => setCode(e.target.value.replace(/\D/g, ""))}
            className={`${input} tracking-widest tabular-nums`}
          />
          <button type="submit" disabled={pending || code.length !== 6} className={`${button.primary} w-full`}>
            {pending ? "Checking…" : "Sign in"}
          </button>
          <button
            type="button"
            disabled={pending}
            onClick={() => {
              setStep("email");
              setCode("");
              setError(null);
            }}
            className={button.quiet}
          >
            Request another code or change email
          </button>
        </form>
      )}

      {error ? (
        <p role="alert" className="mt-3 text-sm text-loss">
          {error}
        </p>
      ) : null}

      {googleClientId ? (
        <div className="mt-8 border-t border-rule pt-6">
          <Script src="https://accounts.google.com/gsi/client" strategy="afterInteractive" onReady={() => setGoogleReady(true)} />
          <div ref={googleButton} className="min-h-11" />
        </div>
      ) : null}
    </div>
  );
}
